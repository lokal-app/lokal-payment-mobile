package com.lokalapps.sdk.payment.juspay

import com.lokalapps.sdk.payment.GatewayResultScope
import com.lokalapps.sdk.payment.LokalPaymentSdk
import com.lokalapps.sdk.payment.TypedPaymentGatewayHandler
import com.lokalapps.sdk.payment.model.GatewayCapability
import com.lokalapps.sdk.payment.model.GatewayMetadata
import com.lokalapps.sdk.payment.model.GatewayReadiness
import com.lokalapps.sdk.payment.model.PaymentGateway
import com.lokalapps.sdk.payment.model.PaymentGatewayEvent
import com.lokalapps.sdk.payment.model.PaymentGatewayEvent.PaymentResult
import com.lokalapps.sdk.core.logging.Log
import kotlinx.serialization.json.JsonObject
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/** Stable, machine-checkable code for a pay() that arrived before [JuspaySdk.configure]. */
internal const val NOT_INITIALIZED_CODE = "juspay_not_initialized"
internal const val NOT_INITIALIZED_MESSAGE = "JuspaySdk.configure() was never called."

/** Stable, machine-checkable code for a Juspay whose last initiate failed. */
internal const val INITIATE_FAILED_CODE = "juspay_initiate_failed"
internal const val INITIATE_FAILED_MESSAGE =
    "HyperSDK could not initiate with the init payload JuspaySdk.configure() was given."

/**
 * Juspay's readiness from its [client]: not ready before [JuspaySdk.configure] (no client yet), and
 * not ready while its last initiate stands failed. An initiate still in flight counts as ready: a
 * payment started then is queued behind it, and ends with it or with [INITIATE_TIMEOUT].
 */
internal fun juspayReadiness(client: JuspayClient?): GatewayReadiness = when {
    client == null -> GatewayReadiness.NotReady(NOT_INITIALIZED_CODE, NOT_INITIALIZED_MESSAGE)
    client.initiateFailed -> GatewayReadiness.NotReady(INITIATE_FAILED_CODE, INITIATE_FAILED_MESSAGE)
    else -> GatewayReadiness.Ready
}

/**
 * Singleton handler for [PaymentGateway.JUSPAY] — registers itself with
 * [LokalPaymentSdk] in its `init` block at process start, same as the
 * Razorpay gateways (Android AndroidX App Startup `Initializer` / iOS
 * `@EagerInitialization`, see `JuspayInitializer`/`JuspayEagerInit.kt`).
 * Registration only means "this gateway module is present" — HyperSDK still
 * needs a host-supplied init payload before it can actually pay, so the
 * host's one [JuspaySdk.configure] call remains required (call it once at app
 * startup, same call on both platforms); [pay] fails gracefully with
 * [NOT_INITIALIZED_CODE] if it's invoked first. No platform handle needed
 * from the host: Android auto-tracks the current Activity (see Core's
 * `HostApp`), iOS looks up the topmost UIViewController
 * fresh whenever HyperSDK needs one.
 *
 * Holds one long-lived [JuspayClient] for the app's lifetime — HyperSDK is
 * initiated once and reused for every [pay] call, not recreated per payment,
 * and never terminated.
 *
 * `internal`, unlike the handler's public [JuspaySdk] façade: this half is gateway plumbing the
 * host never names, which is also what keeps [JuspayConfig] `internal` — a public handler would
 * have to expose its config type in [configSerializer]'s and [handle]'s signatures.
 */
@OptIn(ExperimentalAtomicApi::class)
internal object JuspayGatewayHandler : TypedPaymentGatewayHandler<JuspayConfig> {

    private const val TAG = "Juspay"

    override val gateway: PaymentGateway = PaymentGateway.JUSPAY

    override val metadata: GatewayMetadata = GatewayMetadata(
        moduleVersion = MODULE_VERSION,
        vendorSdkVersion = VENDOR_SDK_VERSION,
    )

    override val configSerializer = JuspayConfig.serializer()

    // HyperSDK renders its UI in-place (Android Fragment) and reports the presented moment via
    // onUiPresented, so the SDK defers to that instead of bracketing the GatewayUi lifecycle.
    override val capabilities: Set<GatewayCapability> = setOf(GatewayCapability.SELF_REPORTS_UI)

    private val client = AtomicReference<JuspayClient?>(null)

    init {
        LokalPaymentSdk.register(this)
    }

    override fun readiness(): GatewayReadiness = juspayReadiness(client.load())

    /**
     * Backs [JuspaySdk.configure] — see its kdoc for the host-facing contract. Safe to call again
     * to refresh HyperSDK's cached init payload; the underlying client is created once, so
     * [tenantId] is honored from the first call only.
     */
    fun configure(
        initPayload: JsonObject,
        tenantId: String,
    ) {
        Log.d { "[$TAG] configure() called, tenantId=$tenantId, firstTime=${client.load() == null}" }
        getOrCreateInitiatedClient(tenantId, initPayload)
    }

    /**
     * Create-once under races: the CAS loser drops its instance and adopts the winner's, which
     * [compareAndExchange][AtomicReference.compareAndExchange] hands back as the witness. No path
     * to obtain a client without initiating (or re-initiating) it with [initPayload] — [configure]
     * has no separate follow-up step to forget.
     */
    private fun getOrCreateInitiatedClient(
        tenantId: String,
        initPayload: JsonObject
    ): JuspayClient {
        val c = client.load() ?: createJuspayClient(tenantId).let { fresh ->
            client.compareAndExchange(null, fresh) ?: fresh
        }
        c.initiate(initPayload)
        return c
    }

    /**
     * The not-initialized guard lives here rather than ahead of the decode: as a
     * [TypedPaymentGatewayHandler] this gateway does not write `pay` itself, so
     * `gateway_checkout_config` is decoded first and a malformed blob is reported as
     * `bad_gateway_config` even when [JuspaySdk.configure] was never called. Both outcomes are
     * a single terminal Failure, which is all a host distinguishes on.
     *
     * Reachable both via LokalPaymentSdk.pay() (registration does not imply
     * [JuspaySdk.configure] has run) and by calling this object's `pay()` directly — either
     * way, fail gracefully rather than crash.
     */
    override suspend fun GatewayResultScope.handle(config: JuspayConfig) {
        val c = client.load() ?: run {
            Log.w { "[$TAG] pay() called before configure()" }
            Log.unexpected(
                NOT_INITIALIZED_CODE,
                keys = mapOf("gateway" to "juspay", "operation" to "pay"),
            ) { "[$TAG] pay() called before JuspaySdk.configure()" }
            sendTerminal(PaymentResult.Failure(NOT_INITIALIZED_CODE, NOT_INITIALIZED_MESSAGE))
            return
        }
        val resultListener = juspayResultListener()
        runUntilClosed(
            start = {
                c.setResultListener(resultListener)
                Log.d { "[$TAG] processing payment" }
                c.process(config.sdkPayload)
            },
            // Identity-checked clear: if a newer pay() has already installed
            // its own listener, this stale flow's teardown must not remove it.
            cleanup = { c.clearResultListener(resultListener) },
        )
    }
}

private const val LISTENER_TAG = "Juspay"

/**
 * The listener one pay() installs on the [JuspayClient]: every callback becomes this scope's UI
 * signal or its single terminal. A top-level function so the mapping is testable without a
 * [JuspayClient], which only exists against a real HyperSDK.
 */
internal fun GatewayResultScope.juspayResultListener(): JuspayResultListener =
    object : JuspayResultListener {
        override fun onUiPresented() {
            Log.d { "[$LISTENER_TAG] UI presented" }
            sendUi(PaymentGatewayEvent.GatewayUi.Presented)
        }

        override fun onResult(data: JsonObject) {
            Log.d {
                "[$LISTENER_TAG] result received, status=${data.juspayStatus()}, errorCode=${data.juspayErrorCode()}"
            }
            sendTerminal(juspayResultToPaymentResult(data))
        }

        override fun onTornDown() {
            Log.w { "[$LISTENER_TAG] HyperSDK torn down mid-payment, settling as pending" }
            // Not a Juspay payload, so no blob is manufactured: the host checks its backend.
            sendTerminal(PaymentResult.Pending(JsonObject(emptyMap())))
        }
    }
