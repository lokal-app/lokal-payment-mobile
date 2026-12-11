package com.lokalapps.sdk.payment.json

import com.lokalapps.sdk.payment.PaymentModuleApi
import com.lokalapps.sdk.payment.model.InvalidPaymentOrderJsonException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject

/**
 * Shared across gateway modules' opaque-config decoders (RazorpayCheckoutConfig,
 * RazorpayCustomUiConfig, JuspayConfig, ...) — real gateway_checkout_config responses
 * commonly carry extra sibling fields a config data class doesn't declare
 * (e.g. order_row_id), which should be tolerated, not rejected. Also used to
 * encode [com.lokalapps.sdk.payment.model.GatewayStatusReport.toJson].
 *
 * For Payment's own modules only: an app that could use it would hold these
 * settings fixed for a whole major version. Its name has to stay, though:
 * [toJsonObject] is inline, so an app that calls it calls this by name.
 */
@PaymentModuleApi
val lenientJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

/**
 * Serializes any `@Serializable` receiver to a [JsonObject] via [lenientJson].
 * The gateway modules use it to turn a typed result type into the opaque blob
 * carried on [com.lokalapps.sdk.payment.model.PaymentResult.Success] /
 * [com.lokalapps.sdk.payment.model.PaymentResult.Pending], but it's a general
 * encode helper. Reified, so the serializer is resolved at the call site — no
 * `.serializer()` argument and no runtime reflection (safe on Kotlin/Native).
 * The receiver must serialize to a JSON object (a data class), not a primitive
 * or array, or [jsonObject] throws.
 */
inline fun <reified T> T.toJsonObject(): JsonObject =
    lenientJson.encodeToJsonElement(this).jsonObject

/**
 * Field readers for the canonical payment-order envelope, shared by
 * [com.lokalapps.sdk.payment.model.toPaymentOrder]. Each rejects a missing or
 * wrong-typed field by throwing [InvalidPaymentOrderJsonException] with the
 * offending field named, so the host sees which part of its backend response
 * violated the contract.
 */
internal fun JsonObject.requiredString(field: String): String {
    val value = this[field] as? JsonPrimitive
    if (value == null || !value.isString) {
        invalidPaymentOrderJson("field '$field' must be a non-null string")
    }
    return value.content
}

internal fun JsonObject.requiredObject(field: String): JsonObject =
    this[field] as? JsonObject
        ?: invalidPaymentOrderJson("field '$field' must be a non-null object")

internal fun JsonObject.optionalObject(field: String): JsonObject? = when (val value = this[field]) {
    null, JsonNull -> null
    is JsonObject -> value
    else -> invalidPaymentOrderJson("field '$field' must be an object or null")
}

internal fun invalidPaymentOrderJson(detail: String): Nothing =
    throw InvalidPaymentOrderJsonException("Payment order JSON is not valid: $detail.")
