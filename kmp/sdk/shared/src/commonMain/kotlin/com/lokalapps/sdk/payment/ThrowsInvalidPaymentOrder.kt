package com.lokalapps.sdk.payment

/**
 * Marks [LokalPaymentSdk.pay], which throws
 * [com.lokalapps.sdk.payment.model.InvalidPaymentOrderJsonException] when the order isn't one it
 * can start. Kotlin doesn't make a caller catch an exception, so a call to `pay` compiles only
 * once the caller has opted in. Wrap the call in `try`/`catch`, then opt in where it is:
 *
 * ```kotlin
 * @OptIn(ThrowsInvalidPaymentOrder::class)
 * fun startPayment(order: JsonElement) {
 *     try {
 *         LokalPaymentSdk.pay(order)
 *     } catch (e: InvalidPaymentOrderJsonException) {
 *         // The backend's order is wrong. No payment started, and no event follows.
 *     }
 * }
 * ```
 *
 * `pay` is stable API: the marker is about the exception, and doesn't mean the function may
 * change. The compiler checks the opt-in, not the `try`. Swift needs none of this: there `pay`
 * already has to be called with `try`.
 */
@RequiresOptIn(
    message = "pay() throws InvalidPaymentOrderJsonException when the order is malformed. Wrap the call in " +
        "try/catch, then add @OptIn(ThrowsInvalidPaymentOrder::class) to the calling function.",
    level = RequiresOptIn.Level.ERROR,
)
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.FUNCTION)
annotation class ThrowsInvalidPaymentOrder
