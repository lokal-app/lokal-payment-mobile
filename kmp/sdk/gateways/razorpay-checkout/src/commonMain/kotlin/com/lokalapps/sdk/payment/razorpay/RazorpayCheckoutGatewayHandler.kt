package com.lokalapps.sdk.payment.razorpay

import com.lokalapps.sdk.payment.GatewayResultScope
import com.lokalapps.sdk.payment.LokalPaymentSdk
import com.lokalapps.sdk.payment.TypedPaymentGatewayHandler
import com.lokalapps.sdk.payment.checkout.MODULE_VERSION
import com.lokalapps.sdk.payment.checkout.VENDOR_SDK_VERSION
import com.lokalapps.sdk.payment.model.GatewayMetadata
import com.lokalapps.sdk.payment.model.PaymentGateway
import com.lokalapps.sdk.core.logging.Log

/**
 * Singleton handler for [PaymentGateway.RAZORPAY_CHECKOUT] — registers
 * itself with [LokalPaymentSdk] in its `init` block, which runs at app
 * startup with zero host code: `RazorpayCheckoutInitializer` (AndroidX App
 * Startup) touches this object on Android, the `@EagerInitialization` hook in
 * `RazorpayCheckoutEagerInit.kt` does on iOS. No platform handle to grab:
 * Android auto-tracks the current Activity and iOS looks up the topmost
 * UIViewController fresh, both via Core's `HostApp`
 * (mirrors JuspayGatewayHandler). Each [pay] call builds its own short-lived platform
 * client.
 */
internal object RazorpayCheckoutGatewayHandler : TypedPaymentGatewayHandler<RazorpayCheckoutConfig> {

    private const val TAG = "RazorpayCheckout"

    override val gateway: PaymentGateway = PaymentGateway.RAZORPAY_CHECKOUT

    override val metadata: GatewayMetadata = GatewayMetadata(
        moduleVersion = MODULE_VERSION,
        vendorSdkVersion = VENDOR_SDK_VERSION,
    )

    override val configSerializer = RazorpayCheckoutConfig.serializer()

    init {
        LokalPaymentSdk.register(this)
    }

    override suspend fun GatewayResultScope.handle(config: RazorpayCheckoutConfig) {
        val client = createRazorpayCheckoutClient()
        val listener = object : RazorpayPaymentResultListener {
            override fun onPaymentSuccess(paymentId: String, orderId: String?, signature: String) {
                Log.d { "[$TAG] payment success, paymentId=$paymentId, orderId=$orderId" }
                sendTerminal(razorpaySuccess(paymentId, orderId, signature))
            }

            override fun onPaymentError(code: Int, description: String?) {
                Log.w { "[$TAG] payment error, code=$code, description=$description" }
                sendTerminal(razorpayErrorToResult(code, description))
            }

            override fun onCheckoutUiDestroyed() {
                Log.w { "[$TAG] checkout UI destroyed before any result, settling as pending" }
                sendTerminal(razorpayUiDestroyed())
            }
        }
        runUntilClosed(
            start = {
                client.setPaymentResultListener(listener)
                Log.d { "[$TAG] opening checkout" }
                client.openCheckout(config)
            },
            cleanup = { client.setPaymentResultListener(null) },
        )
    }
}
