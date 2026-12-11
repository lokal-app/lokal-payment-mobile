package com.lokalapps.sdk.payment.model

import com.lokalapps.sdk.payment.json.invalidPaymentOrderJson
import com.lokalapps.sdk.payment.json.optionalObject
import com.lokalapps.sdk.payment.json.requiredObject
import com.lokalapps.sdk.payment.json.requiredString
import com.lokalapps.sdk.payment.model.PaymentGatewayEvent.PaymentResult
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Gateway-specific cancel signals (e.g. Razorpay's "payment cancelled" error
 * code) are classified into this by each gateway's result mapper, in common
 * code — see PaymentResult.Cancelled.
 */
enum class CancelReason {
    USER_DISMISSED,
    UNKNOWN,
}

/**
 * What a gateway module's [com.lokalapps.sdk.payment.PaymentGatewayHandler.pay] Flow emits:
 * either a non-terminal [GatewayUi] lifecycle signal, or a terminal [PaymentResult] — which is
 * itself a `PaymentGatewayEvent`, so a gateway emits the result directly with no wrapper.
 *
 * [GatewayUi] is non-terminal lifecycle information about the gateway's own UI. [GatewayUi.Presented]
 * arrives at most once, always before the terminal [PaymentResult], and means "the gateway has taken
 * over the screen now (a full-screen sheet, an in-place Fragment/WebView, ...) - it's safe to drop
 * whatever 'please wait' UI you were showing since the call to pay()." For most gateways
 * [com.lokalapps.sdk.payment.LokalPaymentSdk.pay] emits Presented on their behalf, 500 ms after
 * the flow starts, and not at all when the terminal arrives sooner; a gateway that needs slow work *before* its UI can appear declares
 * [com.lokalapps.sdk.payment.model.GatewayCapability.SELF_REPORTS_UI] and emits its own at the right
 * moment instead. The matching
 * [GatewayUi.Dismissed] is synthesized by [com.lokalapps.sdk.payment.LokalPaymentSdk.pay] itself,
 * right before the terminal, whenever a [GatewayUi.Presented] was emitted - so a host always sees
 * the two as a matched pair (or neither), never a lone Presented.
 *
 * The terminal [PaymentResult] is the one required emission - exactly once, ending the flow.
 */
sealed interface PaymentGatewayEvent {

    /**
     * The gateway's own UI lifecycle - a non-terminal, paired signal every gateway produces.
     * [Presented] comes either from the SDK, 500 ms after flow start, or, for a
     * [GatewayCapability.SELF_REPORTS_UI] gateway, from the gateway itself at the precise moment;
     * [com.lokalapps.sdk.payment.LokalPaymentSdk.pay] then guarantees a
     * matching [Dismissed] right before the terminal [PaymentResult], so a host that reacts to
     * [Presented] (pausing a video, hiding a loader, ...) can cleanly undo it on [Dismissed]
     * without having to treat "any terminal" as the dismissal.
     */
    sealed interface GatewayUi : PaymentGatewayEvent {
        data object Presented : GatewayUi
        data object Dismissed : GatewayUi
    }

    /**
     * Terminal state emitted on the Flow returned by each gateway module's
     * pay() (e.g. RazorpayCheckoutGatewayHandler.pay(), RazorpayCustomUiGatewayHandler.pay()).
     * Cancellation is a distinct branch from Failure by design — a user
     * dismissing the checkout sheet is not an error and should not route to
     * a failure UI.
     *
     * Success and Pending carry opaque gateway-specific blobs; Failure carries
     * one when the gateway supplied raw result data. These are not validated
     * outcomes — the SDK never calls a validate endpoint itself. The host
     * forwards available gateway data to its own backend.
     *
     * Each `PaymentResult` **is** a terminal [PaymentGatewayEvent] (the only other
     * events are the non-terminal [PaymentGatewayEvent.GatewayUi] signals),
     * so a gateway's `pay()` emits a result directly — e.g.
     * `sendTerminal(PaymentResult.Failure(code, message))` — with no wrapper.
     *
     * This outcome is deliberately gateway-agnostic: which gateway produced it is
     * routing metadata owned by the entry point, not the payment result — it rides
     * on the [LokalPaymentEvent] envelope that
     * [com.lokalapps.sdk.payment.LokalPaymentSdk.pay] emits, not on the result. A
     * host holding a specific gateway module's own SDK already knows the gateway.
     */
    sealed interface PaymentResult : PaymentGatewayEvent {

        data class Success(val gatewayData: JsonObject) : PaymentResult

        data class Cancelled(val reason: CancelReason) : PaymentResult

        /**
         * A failed attempt. [gatewayData] preserves the gateway's complete raw
         * result object when one exists; SDK-generated and typed native errors
         * leave it `null` rather than manufacturing a provider payload.
         */
        data class Failure(
            val code: String?,
            val message: String,
            val gatewayData: JsonObject? = null,
        ) : PaymentResult

        /**
         * Outcome not yet known. The flow handed off to an external app — a UPI
         * intent launched into PhonePe/GPay/etc. — and control returned, but the
         * client cannot decide the result: the app's response is spoofable, often
         * empty, and a debit can succeed even when the client sees failure. Only
         * the host's backend (webhook or status poll, keyed on the gateway's own
         * transaction reference inside [Pending.gatewayData]) can resolve it.
         *
         * Distinct from [Success] on purpose: both carry only an opaque
         * gateway-specific blob the host forwards to its backend, but [Pending]
         * obliges the host to poll-until-terminal rather than confirm in one shot.
         * UPI Intent, Juspay and Web Checkout can emit this; exhaustiveness
         * forces every consumer to decide how to route an unresolved outcome.
         */
        data class Pending(val gatewayData: JsonObject) : PaymentResult
    }
}

/**
 * What [com.lokalapps.sdk.payment.LokalPaymentSdk.paymentEvents] emits: a gateway's own
 * [PaymentGatewayEvent] wrapped with the routing context only the generic entry
 * point knows.
 *
 * [event] is the gateway's event — a non-terminal [PaymentGatewayEvent.GatewayUi] signal,
 * or a terminal [PaymentResult]. [gateway] is which gateway the backend routed
 * to; it rides here rather than on [PaymentResult] because it's routing metadata,
 * not part of the outcome, and it's always known (`pay` read it from the order's
 * `gateway_checkout`). [paymentOrderId] is the order's `payment_order_id`, the
 * backend's identifier, echoed unchanged on every event. [metadata]
 * is the order's `metadata` object, echoed back verbatim
 * (the SDK never reads or mutates it) so the host can correlate this event to the
 * originating call — `null` when the order carried none.
 */
data class LokalPaymentEvent(
    /** SDK-generated UUID string identifying this specific pay() attempt. */
    val operationId: String,
    /** Backend-generated identifier for the authoritative payment order. */
    val paymentOrderId: String,
    val gateway: PaymentGateway,
    val event: PaymentGatewayEvent,
    val metadata: JsonObject? = null,
) {
    /**
     * The body the host POSTs, unchanged, to its backend's results API for a terminal
     * [PaymentResult]; `null` for a [PaymentGatewayEvent.GatewayUi] signal. The SDK builds it but
     * never sends it.
     *
     * Always carries `payment_order_id`, `gateway_checkout` (the [PaymentGateway.code]) and
     * `status` (`success`, `pending`, `failure` or `cancelled`). The rest appear only when they
     * apply: `gateway_checkout_data` (the gateway's untouched result), `metadata` (echoed from the
     * order), `cancel_reason`, `failure_code` and `failure_message`. A key that doesn't apply is
     * omitted rather than sent as null.
     */
    fun resultBody(): JsonObject? {
        val result = event as? PaymentResult ?: return null
        return buildJsonObject {
            put("payment_order_id", paymentOrderId)
            put("gateway_checkout", gateway.code)
            when (result) {
                is PaymentResult.Success -> {
                    put("status", "success")
                    put("gateway_checkout_data", result.gatewayData)
                }
                is PaymentResult.Pending -> {
                    put("status", "pending")
                    put("gateway_checkout_data", result.gatewayData)
                }
                is PaymentResult.Failure -> {
                    put("status", "failure")
                    result.gatewayData?.let { put("gateway_checkout_data", it) }
                    result.code?.let { put("failure_code", it) }
                    put("failure_message", result.message)
                }
                is PaymentResult.Cancelled -> {
                    put("status", "cancelled")
                    put("cancel_reason", result.reason.name.lowercase())
                }
            }
            metadata?.let { put("metadata", it) }
        }
    }

    /** [resultBody] as JSON text, for Swift, which cannot use a [JsonObject]. */
    fun resultBodyJson(): String? = resultBody()?.toString()
}

/** Thrown when a JSON value cannot be converted to a valid [PaymentOrder]. */
class InvalidPaymentOrderJsonException(message: String) : IllegalArgumentException(message)

/**
 * Converts a host backend response into the SDK's typed [PaymentOrder].
 *
 * The required wire fields are `payment_order_id` (string), `gateway_checkout` (a known
 * [PaymentGateway.code]) and `gateway_checkout_config` (object). `metadata` is optional,
 * but when present it must be an object or JSON null. Unknown root fields are ignored.
 *
 * Always fails loudly rather than degrading: a malformed order is a host
 * backend contract violation, not a payment outcome.
 *
 * @throws InvalidPaymentOrderJsonException when the JSON value has an invalid payment-order shape.
 */
internal fun JsonElement.toPaymentOrder(): PaymentOrder {
    val root = this as? JsonObject ?: invalidPaymentOrderJson("the root value must be an object")
    val gatewayCode = root.requiredString("gateway_checkout")
    val gateway = PaymentGateway.fromCode(gatewayCode)
        ?: invalidPaymentOrderJson("field 'gateway_checkout' contains unknown code '$gatewayCode'")

    return PaymentOrder(
        paymentOrderId = root.requiredString("payment_order_id"),
        gateway = gateway,
        gatewayConfig = root.requiredObject("gateway_checkout_config"),
        metadata = root.optionalObject("metadata"),
    )
}

/**
 * Summary of a [PaymentResult] for logs. Success, Pending and gateway-originated
 * Failure dump their complete gateway blob — including any gateway-specific
 * ids or signatures it carries — so a configured debug log sink receives
 * verbatim whatever the gateway returned.
 */
fun PaymentResult.describeForLog(): String = when (this) {
    is PaymentResult.Success -> "Success(gatewayData=$gatewayData)"
    is PaymentResult.Cancelled -> "Cancelled(reason=$reason)"
    is PaymentResult.Failure -> "Failure(code=$code, message=$message, gatewayData=$gatewayData)"
    is PaymentResult.Pending -> "Pending(gatewayData=$gatewayData)"
}
