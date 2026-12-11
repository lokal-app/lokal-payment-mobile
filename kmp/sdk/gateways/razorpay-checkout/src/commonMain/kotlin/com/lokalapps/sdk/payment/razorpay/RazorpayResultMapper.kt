package com.lokalapps.sdk.payment.razorpay

import com.lokalapps.sdk.payment.json.toJsonObject
import com.lokalapps.sdk.payment.model.CancelReason
import com.lokalapps.sdk.payment.model.PaymentGatewayEvent.PaymentResult
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * Razorpay's own checkout error codes, as passed to
 * RazorpayPaymentResultListener.onPaymentError: the codes Razorpay's
 * SDK reports.
 */
internal object RazorpayErrorCodes {
    const val PAYMENT_CANCELLED = 0
}

/**
 * Razorpay Checkout's success payload, encoded into
 * [PaymentResult.Success.gatewayData] under the keys Razorpay's own verify API
 * uses — the host forwards this blob straight to its backend's
 * signature-verification call, so the SDK itself never inspects it.
 */
@Serializable
internal data class RazorpayCheckoutResult(
    @SerialName("razorpay_payment_id") val paymentId: String,
    @SerialName("razorpay_order_id") val orderId: String?,
    @SerialName("razorpay_signature") val signature: String,
)

/**
 * Normalizes the raw Razorpay listener callbacks into a PaymentResult.
 * This is the "one layer up" classification that RazorpayPaymentResultListener's
 * doc deliberately keeps out of the platform clients — a user dismissing the
 * sheet (PAYMENT_CANCELLED) is a Cancelled, not a Failure.
 */
internal fun razorpaySuccess(paymentId: String, orderId: String?, signature: String): PaymentResult =
    PaymentResult.Success(
        RazorpayCheckoutResult(
            paymentId = paymentId,
            orderId = orderId,
            signature = signature
        ).toJsonObject(),
    )

/**
 * The checkout UI died before Razorpay reported anything. The outcome is unknown, so the host must
 * reconcile the enclosing payment-order ID with its backend rather than treating this as a decline.
 * No provider payload is available because Razorpay never delivered its terminal callback.
 */
internal fun razorpayUiDestroyed(): PaymentResult = PaymentResult.Pending(JsonObject(emptyMap()))

internal fun razorpayErrorToResult(code: Int, description: String?): PaymentResult =
    if (code == RazorpayErrorCodes.PAYMENT_CANCELLED) {
        PaymentResult.Cancelled(CancelReason.USER_DISMISSED)
    } else {
        PaymentResult.Failure(code = code.toString(), message = description ?: "")
    }
