package com.lokalapps.sdk.payment.razorpay

import com.lokalapps.sdk.payment.json.toJsonObject
import com.lokalapps.sdk.payment.model.CancelReason
import com.lokalapps.sdk.payment.model.PaymentGatewayEvent.PaymentResult
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * Razorpay's Custom UI (Razorpay.submit()) error codes, as passed to
 * [RazorpayCustomUiResultListener.onPaymentError]: the codes Razorpay's
 * SDK reports for submit(). Note the cancellation code differs from
 * `:razorpay-checkout`'s (0).
 */
internal object RazorpayCustomUiErrorCodes {
    const val PAYMENT_CANCELLED = 5
}

/**
 * Raw callback forwarded as-is from the platform Razorpay SDK's
 * Razorpay.submit(). Not shared with `:razorpay-checkout`'s listener —
 * submit()'s callback contract (and its cancellation code) differs from
 * Checkout.open()'s. Classifying `code` into cancellation vs. a real failure
 * happens one layer down, below.
 */
internal interface RazorpayCustomUiResultListener {
    fun onPaymentSuccess(paymentId: String, orderId: String?, signature: String)
    fun onPaymentError(code: Int, description: String?)

    /**
     * Not a Razorpay callback: reported by the platform client itself when the UI it handed the
     * payment to was destroyed before Razorpay could call either of the above, which makes a real
     * result impossible (Razorpay reports only to the exact Activity that called submit(), and this
     * flow's WebView bridge dies with it). Its own callback rather than an `onPaymentError` code so
     * the classification stays below, with the rest - see [razorpayCustomUiUiDestroyed].
     */
    fun onUiDestroyed()

    /**
     * Not a Razorpay callback: the UPI app returned an Activity result, but Razorpay did not turn it
     * into a success or error callback within the bounded grace period. The Activity is still alive,
     * so the platform client deliberately settles the operation as pending before finishing it.
     */
    fun onCallbackTimeout()
}

/**
 * Razorpay Custom UI's success payload, encoded into
 * [PaymentResult.Success.gatewayData] under the keys Razorpay's own verify API
 * uses. Mirrors `:razorpay-checkout`'s RazorpayCheckoutResult — the host
 * forwards this blob straight to its backend's signature-verification call.
 */
@Serializable
internal data class RazorpayCustomUiResult(
    @SerialName("razorpay_payment_id") val paymentId: String,
    @SerialName("razorpay_order_id") val orderId: String?,
    @SerialName("razorpay_signature") val signature: String,
)

/**
 * Normalizes the raw Razorpay Custom UI (submit()) listener callbacks into a
 * PaymentResult. Mirrors `:razorpay-checkout`'s RazorpayResultMapper, but
 * against this flow's own cancellation code.
 */
internal fun razorpayCustomUiSuccess(paymentId: String, orderId: String?, signature: String): PaymentResult =
    PaymentResult.Success(
        RazorpayCustomUiResult(
            paymentId = paymentId,
            orderId = orderId,
            signature = signature
        ).toJsonObject(),
    )

/**
 * The Custom UI payment's host UI died before Razorpay reported anything. The outcome is unknown,
 * and because this flow can hand off to an external UPI app the user may already have paid. The host
 * must reconcile the enclosing payment-order ID with its backend. No provider payload is available.
 */
internal fun razorpayCustomUiUiDestroyed(): PaymentResult =
    PaymentResult.Pending(JsonObject(emptyMap()))

/**
 * Razorpay received the UPI Activity result but did not report a terminal callback before the proxy's
 * grace period expired. The host must reconcile the payment with its backend, just as it does when the
 * proxy is destroyed with an unknown outcome.
 */
internal fun razorpayCustomUiCallbackTimedOut(): PaymentResult =
    PaymentResult.Pending(JsonObject(emptyMap()))

/**
 * Identifies a direct UPI-app handoff from the launch data controlled by the merchant. This deliberately
 * does not depend on Razorpay's current internal Activity request code (`99`), which is not public API
 * and can change between vendor SDK releases.
 */
internal fun isRazorpayCustomUiUpiIntent(upiAppPackage: String?): Boolean =
    !upiAppPackage.isNullOrBlank()

/**
 * Identifies the explicit UPI activity result emitted when the user backs out of Razorpay Custom UI.
 * Kept pure so the vendor-result classification can be covered without an Android Activity test.
 */
internal fun isRazorpayCustomUiBackPressed(status: String?, reason: String?): Boolean =
    status.equals("Failed", ignoreCase = true) && reason.equals("BACK_PRESSED", ignoreCase = true)

internal fun razorpayCustomUiErrorToResult(code: Int, description: String?): PaymentResult =
    if (code == RazorpayCustomUiErrorCodes.PAYMENT_CANCELLED) {
        PaymentResult.Cancelled(CancelReason.USER_DISMISSED)
    } else {
        PaymentResult.Failure(code = code.toString(), message = description ?: "")
    }
