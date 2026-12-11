package com.lokalapps.sdk.payment.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonObject

/**
 * Matches the gateway identifier the backend sends in its create-order
 * response, as `gateway_checkout`; the SDK maps that code to this enum (via
 * [fromCode]) when it reads the order passed to `pay`. The code also says
 * which shape to expect in `gateway_checkout_config`. Each entry is implemented by its corresponding opt-in
 * gateway module.
 *
 * Serializes by [code] (e.g. `"juspay"`) — see [GatewayStatusReport.toJson].
 */
@Serializable(with = PaymentGateway.Serializer::class)
enum class PaymentGateway(val code: String) {
    RAZORPAY_CHECKOUT("razorpay_checkout"),
    NATIVE_IAP("native_iap"),
    RAZORPAY_CUSTOM_UI("razorpay_custom_ui"),
    JUSPAY("juspay"),
    UPI_INTENT("upi_intent"),
    WEB_CHECKOUT("web_checkout");

    companion object {
        fun fromCode(code: String): PaymentGateway? = entries.firstOrNull { it.code == code }
    }

    /** Encodes/decodes by [code] (e.g. `"juspay"`), not the enum entry name. */
    object Serializer : KSerializer<PaymentGateway> {
        override val descriptor: SerialDescriptor =
            PrimitiveSerialDescriptor("PaymentGateway", PrimitiveKind.STRING)

        override fun serialize(encoder: Encoder, value: PaymentGateway) =
            encoder.encodeString(value.code)

        override fun deserialize(decoder: Decoder): PaymentGateway {
            val code = decoder.decodeString()
            return fromCode(code)
                ?: throw SerializationException("Unknown gateway code: $code")
        }
    }
}

/**
 * The decoded order [com.lokalapps.sdk.payment.LokalPaymentSdk.pay] works
 * with. The host hands `pay` its backend's create-order response as it
 * arrived and [toPaymentOrder] validates that envelope into this shape; the
 * SDK never makes the backend call itself.
 *
 * gatewayConfig stays opaque here — it's only parsed once matched against
 * [gateway] (e.g. RazorpayCheckoutConfig for PaymentGateway.RAZORPAY_CHECKOUT).
 *
 * [paymentOrderId] is the backend's stable, non-null payment-order identifier.
 * The SDK does not interpret it; every [LokalPaymentEvent] echoes it so the host
 * can correlate terminal results with the authoritative backend order.
 *
 * [metadata] is host-owned passthrough: the SDK never reads it and no gateway
 * ever sees it — whatever the host attaches here (its own order ref, analytics
 * tags, screen context) is echoed back verbatim on [LokalPaymentEvent.metadata]
 * so the host can correlate the result to the call. `null` means none supplied.
 */
internal data class PaymentOrder(
    val paymentOrderId: String,
    val gateway: PaymentGateway,
    val gatewayConfig: JsonObject,
    val metadata: JsonObject? = null,
)
