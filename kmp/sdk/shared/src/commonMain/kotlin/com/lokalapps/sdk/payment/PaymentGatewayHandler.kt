package com.lokalapps.sdk.payment

import com.lokalapps.sdk.payment.model.GatewayCapability
import com.lokalapps.sdk.payment.model.GatewayMetadata
import com.lokalapps.sdk.payment.model.GatewayReadiness
import com.lokalapps.sdk.payment.model.PaymentGateway
import com.lokalapps.sdk.payment.model.PaymentGatewayEvent
import com.lokalapps.sdk.payment.model.PaymentGatewayEvent.PaymentResult
import com.lokalapps.sdk.payment.model.describeForLog
import com.lokalapps.sdk.payment.json.lenientJson
import com.lokalapps.sdk.core.logging.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonObject
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/**
 * Implemented by each gateway module's own handler singleton `object` (e.g.
 * RazorpayCheckoutGatewayHandler, RazorpayCustomUiGatewayHandler, JuspayGatewayHandler). Each
 * singleton registers itself with [LokalPaymentSdk] in its `init` block, and the
 * gateway module arranges for that to run at app startup with zero host
 * code — an AndroidX App Startup `Initializer` on Android, an
 * `@EagerInitialization` hook on iOS. A gateway needing host-supplied setup
 * data (Juspay's init payload) still registers this way; the host's separate
 * `configure(...)` call is what makes it payable. Registration is app-lifetime;
 * handlers are objects, so there is nothing to dispose or unregister.
 *
 * No UI handle to construct with — each concrete handler reads its own
 * current Activity/UIViewController from Core's `HostApp`
 * at call time instead of taking one from the host. [pay] receives only the
 * opaque `gateway_checkout_config` blob: [LokalPaymentSdk]
 * has already parsed the create-order envelope and routed by gateway, so the
 * handler never re-parses the response or re-checks the gateway. The blob
 * stays a raw [JsonObject] here because its typed shape (e.g.
 * RazorpayCheckoutConfig) is a gateway-module type [LokalPaymentSdk] can't
 * see — the owning module decodes it.
 */
@PaymentModuleApi
interface PaymentGatewayHandler {
    val gateway: PaymentGateway
    val metadata: GatewayMetadata

    /**
     * Whether this handler can actually process a payment right now.
     * Checked live on every [LokalPaymentSdk.gatewayStatus] call — unlike
     * registration, this can flip during the app's lifetime (e.g. Juspay
     * becomes [GatewayReadiness.Ready] only after the host calls its
     * `configure()`). Defaults to always ready: most gateways need no
     * host-supplied setup beyond registration.
     */
    fun readiness(): GatewayReadiness = GatewayReadiness.Ready

    /**
     * Static capabilities the SDK reads to drive gateway-agnostic behavior — currently the
     * [PaymentGatewayEvent.GatewayUi] lifecycle (see [GatewayCapability.SELF_REPORTS_UI]). Empty by
     * default: most gateways rely on the SDK's default handling.
     */
    val capabilities: Set<GatewayCapability> get() = emptySet()

    fun pay(gatewayConfig: JsonObject): Flow<PaymentGatewayEvent>
}

/** Stable, machine-checkable code for a malformed `gateway_checkout_config` blob (any gateway). */
@PaymentModuleApi
const val BAD_GATEWAY_CONFIG: String = "bad_gateway_config"

/** Stable, machine-checkable code reported (never sent to a host) for a duplicate terminal emission. */
private const val DUPLICATE_TERMINAL_RESULT: String = "duplicate_terminal_result"

/** Stable internal diagnostic for gateway-specific teardown that throws. */
private const val GATEWAY_CLEANUP_FAILED: String = "gateway_cleanup_failed"

/** Stable internal diagnostic for a terminal event whose flow was already unavailable. */
private const val TERMINAL_DELIVERY_FAILED: String = "terminal_delivery_failed"

/** Stable internal diagnostic for a payment settled by [GATEWAY_RESULT_TIMEOUT] instead of its gateway. */
private const val GATEWAY_RESULT_TIMED_OUT: String = "gateway_result_timed_out"

/**
 * How long [GatewayResultScope.runUntilClosed] waits for a gateway's terminal result before settling
 * the payment itself. A safety net for a gateway that never reports, not a limit on paying: it is far
 * above what a UPI or Juspay flow legitimately takes, so a payment that reaches it is one whose
 * outcome the client can no longer learn.
 */
internal val GATEWAY_RESULT_TIMEOUT: Duration = 30.minutes

/**
 * A [PaymentGatewayHandler] whose [pay] is always the same shape: decode `gateway_checkout_config` into
 * [T] via [configSerializer], then hand it to [handle]. Gateways implement this instead of
 * [PaymentGatewayHandler] directly and never write `pay(gatewayConfig: JsonObject)` themselves,
 * so routing through [gatewayCallbackFlow] — and with it the decode-or-fail and
 * exactly-one-terminal contracts — can't be skipped. A gateway needing a check *before* the
 * decode puts it at the top of [handle] instead (see `JuspayGatewayHandler`'s not-initialized
 * guard).
 *
 * [T] appears in this interface's member signatures, so a `public` handler would need a `public`
 * [T] — Kotlin forbids a public declaration from exposing an `internal` type. Keep handlers
 * `internal` and their config types stay `internal` too; a gateway with a host-facing API exposes
 * it as a separate public façade instead (`JuspaySdk` fronting `JuspayGatewayHandler`).
 */
@PaymentModuleApi
interface TypedPaymentGatewayHandler<T> : PaymentGatewayHandler {
    val configSerializer: KSerializer<T>

    override fun pay(gatewayConfig: JsonObject): Flow<PaymentGatewayEvent> =
        gatewayCallbackFlow(gatewayConfig, configSerializer) { config -> handle(config) }

    suspend fun GatewayResultScope.handle(config: T)
}

/**
 * Runs [block] with a [GatewayResultScope] and [gatewayConfig] already decoded into the gateway's
 * own typed config [T] — the single way a gateway's flow is built, so both the
 * config-decode-or-fail step and the "emit exactly one terminal event" contract are enforced
 * centrally rather than hand-rolled per gateway. [TypedPaymentGatewayHandler.pay] is its only
 * caller in practice; it stays public for a handler that must write its own `pay`.
 *
 * A decode failure becomes a single terminal
 * [PaymentResult.Failure] (code [BAD_GATEWAY_CONFIG]) followed by
 * flow completion — not an uncaught flow exception — before [block] ever runs. The failing gateway
 * is identifiable from the enclosing [com.lokalapps.sdk.payment.model.LokalPaymentEvent] envelope,
 * so this stays gateway-agnostic.
 *
 * [serializer] is passed as a value rather than derived from [T]: it's an ordinary (non-reified)
 * generic here, since [TypedPaymentGatewayHandler] is an interface and can't reify it.
 */
@PaymentModuleApi
fun <T> gatewayCallbackFlow(
    gatewayConfig: JsonObject,
    serializer: KSerializer<T>,
    block: suspend GatewayResultScope.(T) -> Unit,
): Flow<PaymentGatewayEvent> = callbackFlow {
    val scope = GatewayResultScope(this)
    val config = runCatching { lenientJson.decodeFromJsonElement(serializer, gatewayConfig) }.getOrElse { e ->
        Log.e(throwable = e, tag = BAD_GATEWAY_CONFIG) { "Unparseable gateway_config: ${e.message}" }
        Log.nonFatal(
            e,
            extras = mapOf(
                "code" to BAD_GATEWAY_CONFIG,
                "exception_type" to (e::class.simpleName ?: "unknown")
            ),
        ) { "Unparseable gateway_config: ${e.message}" }
        scope.sendTerminal(PaymentResult.Failure(BAD_GATEWAY_CONFIG, "Unparseable gateway_config: ${e.message}"))
        return@callbackFlow
    }
    scope.block(config)
}

/**
 * Scopes a gateway's [PaymentGatewayHandler.pay] body to the two things it's allowed to emit:
 * an optional non-terminal [PaymentGatewayEvent.GatewayUi] signal via [sendUi], and exactly one
 * terminal [PaymentResult] via [sendTerminal]. [runUntilClosed] centralizes startup and guaranteed
 * cleanup; [close] and [launch] provide the remaining narrow `ProducerScope` capabilities needed
 * by the bad-config short-circuit and gateways whose result arrives on a side channel.
 */
@PaymentModuleApi
@OptIn(ExperimentalAtomicApi::class)
class GatewayResultScope internal constructor(
    private val producerScope: ProducerScope<PaymentGatewayEvent>,
) {
    private val terminalSent = AtomicBoolean(false)

    /** Passthrough for the non-terminal [PaymentGatewayEvent.GatewayUi] signal — no guard needed. */
    fun sendUi(event: PaymentGatewayEvent.GatewayUi) {
        producerScope.trySend(event)
    }

    /**
     * Sends [result] as the terminal event and closes the flow. A second call (from any gateway,
     * ever) is a contract violation: it's reported via [Log.nonFatal] and dropped — not forwarded,
     * since a host only expects one. A vendor SDK that re-fires its terminal callback is handled by
     * this drop, so a gateway never needs to guard the call itself.
     */
    fun sendTerminal(result: PaymentResult) {
        if (!terminalSent.compareAndSet(expectedValue = false, newValue = true)) {
            val e = IllegalStateException("Duplicate terminal PaymentResult: ${result.describeForLog()}")
            Log.e(throwable = e, tag = DUPLICATE_TERMINAL_RESULT) { e.message ?: DUPLICATE_TERMINAL_RESULT }
            Log.nonFatal(e, extras = mapOf("code" to DUPLICATE_TERMINAL_RESULT)) {
                "Gateway attempted a second terminal PaymentResult emission"
            }
            return
        }
        val delivery = producerScope.trySend(result)
        if (delivery.isFailure) {
            val error = IllegalStateException("Terminal PaymentResult could not be delivered to the gateway flow.")
            // Do not include `result`: gatewayData on success, pending or
            // failure can contain signatures, transaction references or other
            // sensitive values.
            runCatching {
                Log.e(throwable = error, tag = TERMINAL_DELIVERY_FAILED) {
                    "Gateway terminal result could not be delivered"
                }
                Log.nonFatal(error, extras = mapOf("code" to TERMINAL_DELIVERY_FAILED)) {
                    "Gateway terminal result could not be delivered"
                }
            }
        }
        producerScope.close()
    }

    /**
     * Runs gateway-specific listener/session installation and launch in [start], keeps the
     * callback flow alive until it closes, and guarantees [cleanup] for normal terminal
     * completion, collector cancellation, and synchronous startup failure.
     *
     * Cleanup failures are diagnostic-only: teardown must not replace the original payment
     * result or startup exception that caused this scope to close.
     *
     * A gateway that reports nothing for [GATEWAY_RESULT_TIMEOUT] after [start] returns is settled
     * here as [PaymentResult.Pending] with an empty gateway blob: the payment's real state is
     * unknown, so the host checks its backend. It goes through [sendTerminal] like any other
     * result, so a gateway result racing the timeout still yields exactly one terminal, and
     * [cleanup] runs as it does for a gateway's own result.
     */
    suspend fun runUntilClosed(
        start: suspend () -> Unit,
        cleanup: () -> Unit,
    ) {
        var timeout: Job? = null
        try {
            start()
            // Cancelled below: a live child would keep the flow open after its terminal.
            timeout = producerScope.launch {
                delay(GATEWAY_RESULT_TIMEOUT)
                settleTimedOut()
            }
            producerScope.awaitClose {}
        } finally {
            timeout?.cancel()
            try {
                cleanup()
            } catch (t: Throwable) {
                runCatching {
                    Log.e(throwable = t, tag = GATEWAY_CLEANUP_FAILED) {
                        "Gateway flow cleanup failed"
                    }
                    Log.nonFatal(t, extras = mapOf("code" to GATEWAY_CLEANUP_FAILED)) {
                        "Gateway flow cleanup failed"
                    }
                }
            }
        }
    }

    private fun settleTimedOut() {
        // Lost the race to a real result: nothing to settle, and not a duplicate worth reporting.
        if (terminalSent.load()) return
        Log.w { "No gateway result after $GATEWAY_RESULT_TIMEOUT, settling the payment as pending" }
        Log.unexpected(
            GATEWAY_RESULT_TIMED_OUT,
            keys = mapOf("code" to GATEWAY_RESULT_TIMED_OUT),
        ) { "Gateway reported no terminal result within $GATEWAY_RESULT_TIMEOUT" }
        sendTerminal(PaymentResult.Pending(JsonObject(emptyMap())))
    }

    fun close(cause: Throwable? = null) = producerScope.close(cause)

    /**
     * Launches [block] as a child of the flow's own scope, for a gateway whose terminal result can
     * arrive on a separate stream instead of the call it started with (`:native-iap` waiting on
     * StoreKit's `transactionUpdates` after a deferred purchase). Cancelled with the flow like any
     * child coroutine. Deliberately a narrow passthrough rather than making this scope a
     * `CoroutineScope`, which would reopen the whole coroutine surface this type exists to narrow.
     */
    fun launch(block: suspend CoroutineScope.() -> Unit): Job = producerScope.launch { block() }
}
