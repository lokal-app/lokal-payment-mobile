package com.lokalapps.sdk.payment.webcheckout

import com.lokalapps.sdk.payment.GatewayResultScope
import com.lokalapps.sdk.payment.LokalPaymentSdk
import com.lokalapps.sdk.payment.TypedPaymentGatewayHandler
import com.lokalapps.sdk.payment.model.CancelReason
import com.lokalapps.sdk.payment.model.GatewayMetadata
import com.lokalapps.sdk.payment.model.PaymentGateway
import com.lokalapps.sdk.payment.model.PaymentGatewayEvent.PaymentResult
import com.lokalapps.sdk.payment.model.describeForLog
import com.lokalapps.sdk.payment.webview.WebViewConfig
import com.lokalapps.sdk.payment.webview.WebViewListener
import com.lokalapps.sdk.payment.webview.WebViewRequest
import com.lokalapps.sdk.payment.webview.createWebViewSession
import com.lokalapps.sdk.core.logging.Log

/** GatewayMetadata.vendorSdkVersion sentinel — this gateway wraps no vendor SDK. */
private const val NO_VENDOR_SDK = "none"

/** JS global the page reaches the bridge through; the RN shim relays to it. */
private const val BRIDGE_NAME = "LokalBridge"

/**
 * Singleton handler for [PaymentGateway.WEB_CHECKOUT] — runs the backend-built
 * hosted gateway web app inside the `:webview` module and maps the
 * one event the page reports to a terminal [PaymentResult]. Provider-agnostic:
 * the payment provider is chosen by the backend and baked into the
 * gateway URL; this SDK never names it, and never sees card data or secrets.
 *
 * Registers with [LokalPaymentSdk] in its `init` block at app startup with zero
 * host code — `WebCheckoutInitializer` (AndroidX App Startup) on Android, the
 * `@EagerInitialization` hook in `WebCheckoutEagerInit.kt` on iOS. Works on both
 * platforms (the WebView is cross-platform), so there is no `registerUnavailable`.
 */
internal object WebCheckoutGatewayHandler : TypedPaymentGatewayHandler<WebCheckoutConfig> {

    private const val TAG = "WebCheckout"

    override val gateway: PaymentGateway = PaymentGateway.WEB_CHECKOUT

    override val metadata: GatewayMetadata = GatewayMetadata(
        moduleVersion = MODULE_VERSION,
        vendorSdkVersion = NO_VENDOR_SDK,
    )

    override val configSerializer = WebCheckoutConfig.serializer()

    init {
        LokalPaymentSdk.register(this)
    }

    /**
     * Opens the backend-built hosted-gateway URL in a WebView and emits exactly
     * one terminal [PaymentResult] from the one event the page reports:
     * `SUCCESS → Success`, `FAILED`/`EXPIRED`/`GATEWAY_ERROR → Failure`,
     * `PROCESSING`/`PENDING → Pending`, `CANCELLED` (or the view being dismissed
     * with no event) `→ Cancelled`. The result is **advisory** — as with UPI
     * intent, the host must confirm final state with its own backend.
     */
    override suspend fun GatewayResultScope.handle(config: WebCheckoutConfig) {
        val bridgeHost = checkoutBridgeHost(config.gatewayUrl)
        if (bridgeHost == null) {
            sendTerminal(
                PaymentResult.Failure(
                    code = INVALID_CHECKOUT_URL,
                    message = "Checkout URL must be an absolute HTTPS URL.",
                ),
            )
            return
        }

        // First-wins: the page posts one event and closes; a bridge event then
        // dismisses the view, whose onClosed must not overwrite the real result — sendTerminal's
        // own guard is what actually enforces this.
        fun settle(result: PaymentResult) {
            Log.d { "[$TAG] settling with ${result.describeForLog()}" }
            sendTerminal(result)
        }

        val webConfig = WebViewConfig(
            bridgeName = BRIDGE_NAME,
            handlers = webCheckoutHandlers(onResult = { settle(it) }),
            userScripts = listOf(REACT_NATIVE_BRIDGE_SHIM),
            bridgeHosts = setOf(bridgeHost),
            listener = object : WebViewListener {
                // Dismissed (Android hardware back) with no terminal event yet →
                // user cancellation.
                override fun onClosed() {
                    Log.d { "[$TAG] view closed with no terminal event yet" }
                    settle(PaymentResult.Cancelled(CancelReason.USER_DISMISSED))
                }

                override fun onError(code: String, message: String) {
                    Log.w { "[$TAG] webview error, code=$code, message=$message" }
                    settle(PaymentResult.Failure(code, message))
                }
            },
        )

        val session = createWebViewSession(webConfig)
        runUntilClosed(
            start = {
                Log.d { "[$TAG] loading gateway url" }
                session.load(WebViewRequest.Url(config.gatewayUrl))
            },
            cleanup = { session.close() },
        )
    }

    private const val INVALID_CHECKOUT_URL = "invalid_checkout_url"
}
