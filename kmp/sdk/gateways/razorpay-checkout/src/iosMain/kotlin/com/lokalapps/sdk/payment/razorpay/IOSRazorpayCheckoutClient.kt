package com.lokalapps.sdk.payment.razorpay

import vendor.razorpay.RazorpayCheckout
import vendor.razorpay.RazorpayPaymentCompletionProtocolWithDataProtocol
import com.lokalapps.sdk.core.app.HostApp
import com.lokalapps.sdk.payment.json.toPlainMap
import kotlinx.cinterop.ExperimentalForeignApi
import platform.darwin.NSObject
import platform.posix.int32_t

/**
 * Standard order-based checkout responses include razorpay_order_id /
 * razorpay_signature per Razorpay's own (cross-platform) API docs, same
 * keys used server-side for signature validation. This client relies on
 * the iOS SDK's success data carrying the same keys.
 */
private const val KEY_RAZORPAY_ORDER_ID = "razorpay_order_id"
private const val KEY_RAZORPAY_SIGNATURE = "razorpay_signature"

@OptIn(ExperimentalForeignApi::class)
internal actual fun createRazorpayCheckoutClient(): RazorpayCheckoutClient = IOSRazorpayCheckoutClient()

@OptIn(ExperimentalForeignApi::class)
internal class IOSRazorpayCheckoutClient : RazorpayCheckoutClient {

    private var listener: RazorpayPaymentResultListener? = null
    private var razorpay: RazorpayCheckout? = null

    private val paymentCompletionDelegate =
        object : NSObject(), RazorpayPaymentCompletionProtocolWithDataProtocol {
            override fun onPaymentSuccess(payment_id: String, andData: Map<Any?, *>?) {
                listener?.onPaymentSuccess(
                    paymentId = payment_id,
                    orderId = andData?.get(KEY_RAZORPAY_ORDER_ID) as? String,
                    signature = andData?.get(KEY_RAZORPAY_SIGNATURE) as? String ?: "",
                )
            }

            override fun onPaymentError(code: int32_t, description: String, andData: Map<Any?, *>?) {
                listener?.onPaymentError(code, description)
            }
        }

    @Suppress("UNCHECKED_CAST")
    override fun openCheckout(config: RazorpayCheckoutConfig) {
        val viewController = HostApp.topViewController()
        if (viewController == null) {
            listener?.onPaymentError(VIEW_CONTROLLER_UNAVAILABLE_ERROR, "razorpay_no_view_controller")
            return
        }
        val instance = RazorpayCheckout.initWithKey(config.razorpayKey, andDelegateWithData = paymentCompletionDelegate)
        razorpay = instance
        instance.open(
            config.data.toPlainMap(),
            displayController = viewController,
        )
    }

    override fun setPaymentResultListener(listener: RazorpayPaymentResultListener?) {
        this.listener = listener
    }

    private companion object {
        // Non-zero so the orchestrator classifies it as a failure, not a cancel
        // (cancel is Razorpay's own code 0).
        const val VIEW_CONTROLLER_UNAVAILABLE_ERROR = 2
    }
}
