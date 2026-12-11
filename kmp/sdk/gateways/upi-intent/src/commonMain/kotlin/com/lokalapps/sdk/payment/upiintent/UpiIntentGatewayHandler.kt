package com.lokalapps.sdk.payment.upiintent

import com.lokalapps.sdk.payment.GatewayResultScope
import com.lokalapps.sdk.payment.LokalPaymentSdk
import com.lokalapps.sdk.payment.TypedPaymentGatewayHandler
import com.lokalapps.sdk.payment.json.toJsonObject
import com.lokalapps.sdk.payment.model.CancelReason
import com.lokalapps.sdk.payment.model.GatewayMetadata
import com.lokalapps.sdk.payment.model.PaymentGateway
import com.lokalapps.sdk.payment.model.PaymentGatewayEvent.PaymentResult
import com.lokalapps.sdk.core.logging.Log
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** GatewayMetadata.vendorSdkVersion sentinel — this gateway wraps no vendor SDK. */
private const val NO_VENDOR_SDK = "none"

/**
 * Singleton handler for [PaymentGateway.UPI_INTENT] — registers itself with
 * [LokalPaymentSdk] in its `init` block, which runs at app startup with zero
 * host code: `UpiIntentInitializer` (AndroidX App Startup) touches this object
 * on Android, the `@EagerInitialization` hook in `UpiIntentEagerInit.kt` does
 * on iOS. The real handler is registered on **both**
 * platforms (iOS UPI intent works via `UIApplication.openURL`), so there is no
 * `registerUnavailable`.
 *
 * No platform handle to grab: the Android client reads the current Activity
 * from Core's `HostApp` and iOS uses the shared UIApplication, both
 * at call time. Each [pay] builds its own short-lived platform client.
 */
internal object UpiIntentGatewayHandler : TypedPaymentGatewayHandler<UpiIntentConfig> {

    private const val TAG = "UpiIntent"

    override val gateway: PaymentGateway = PaymentGateway.UPI_INTENT

    override val metadata: GatewayMetadata = GatewayMetadata(
        moduleVersion = MODULE_VERSION,
        vendorSdkVersion = NO_VENDOR_SDK,
    )

    override val configSerializer = UpiIntentConfig.serializer()

    init {
        LokalPaymentSdk.register(this)
    }

    /**
     * Launches the backend-built `upi://…` deep link and emits exactly one
     * terminal [PaymentResult]: [PaymentResult.Pending] once control is handed
     * to a UPI app (the host must then resolve the real outcome via its
     * backend), or [PaymentResult.Failure] if no UPI app could take it. Never
     * a [PaymentResult.Success] — an on-device UPI result can't be trusted.
     */
    override suspend fun GatewayResultScope.handle(config: UpiIntentConfig) {
        val txnRef = config.resolveTxnRef()
        reportRejectedUrlSchemes(config, txnRef)
        val client = createUpiIntentClient()
        val listener = object : UpiIntentResultListener {
            override fun onPending(clientHint: ClientStatus, app: String?) {
                Log.d { "[$TAG] pending, txnRef=$txnRef, clientHint=$clientHint, app=$app" }
                sendTerminal(
                    PaymentResult.Pending(
                        UpiIntentPendingResult(
                            txnRef = txnRef,
                            clientHint = clientHint.name,
                            upiApp = app,
                        ).toJsonObject()
                    )
                )
            }

            override fun onFailure(code: String, message: String) {
                Log.w { "[$TAG] failure, code=$code, message=$message" }
                sendTerminal(PaymentResult.Failure(code, message))
            }

            override fun onCancelled() {
                Log.d { "[$TAG] cancelled by user" }
                sendTerminal(PaymentResult.Cancelled(CancelReason.USER_DISMISSED))
            }

            override fun onUiDestroyed(afterHandoff: Boolean, app: String?) {
                // UI destruction is not an explicit decline. Settle as Pending so every interrupted
                // flow follows the same backend-reconciliation path. Keep the handoff distinction in
                // diagnostics because it indicates whether money may already have started moving.
                Log.w {
                    "[$TAG] UI destroyed ${if (afterHandoff) "after" else "before"} handoff, " +
                        "txnRef=$txnRef, app=$app, resolving as pending"
                }
                sendTerminal(
                    PaymentResult.Pending(
                        UpiIntentPendingResult(
                            txnRef = txnRef,
                            clientHint = ClientStatus.UNKNOWN.name,
                            upiApp = app,
                        ).toJsonObject()
                    )
                )
            }
        }
        runUntilClosed(
            start = {
                client.setResultListener(listener)
                Log.d { "[$TAG] launching UPI intent, txnRef=$txnRef" }
                client.launch(config)
            },
            cleanup = { client.setResultListener(null) },
        )
    }
}

/** Non-fatal event for an allow-list long-form `url_scheme` the SDK could not use to open the app. */
private const val URL_SCHEME_REJECTED = "upi_intent_url_scheme_rejected"

/**
 * Reports a backend long-form `url_scheme` that was not used to open its app. The payment still
 * goes ahead with the built-in link shape, so without this a malformed value looks exactly like
 * the short form having been sent. Raised on both platforms although only iOS reads the field: the
 * value is wrong in the order itself, and the larger Android traffic surfaces it sooner.
 */
private fun reportRejectedUrlSchemes(config: UpiIntentConfig, txnRef: String) {
    val rejected = config.rejectedUrlSchemes()
    if (rejected.isEmpty()) return
    Log.unexpected(
        URL_SCHEME_REJECTED,
        keys = mapOf(
            "txn_ref" to txnRef,
            "url_schemes" to rejected.joinToString(",") { it.urlScheme.orEmpty() },
        ),
    ) { "UPI intent allow-list has an unusable long-form url_scheme; using the built-in link shape" }
}

/**
 * The Pending payload encoded into [PaymentResult.Pending.gatewayData]: the
 * merchant transaction reference the host's backend polls on, plus the advisory
 * [ClientStatus] the UPI app reported (never authoritative — UX flavor only).
 * [upiApp] is the app control was handed to — its package name on Android, its
 * URL scheme on iOS — so the backend can compare handoffs with completed
 * payments per app; `null` when the launch named no specific app.
 */
@Serializable
private data class UpiIntentPendingResult(
    @SerialName("txn_ref") val txnRef: String,
    @SerialName("client_hint") val clientHint: String,
    @SerialName("upi_app") val upiApp: String?,
)
