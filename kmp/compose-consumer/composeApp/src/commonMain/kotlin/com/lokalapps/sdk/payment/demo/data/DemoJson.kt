package com.lokalapps.sdk.payment.demo

import com.lokalapps.sdk.payment.model.GatewayStatusReport
import com.lokalapps.sdk.payment.model.LokalPaymentEvent
import com.lokalapps.sdk.payment.model.PaymentGatewayEvent
import com.lokalapps.sdk.payment.upi.UpiApp
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

private val demoJson = Json {
    ignoreUnknownKeys = true
    prettyPrint = true
    prettyPrintIndent = "  "
}

internal val defaultJuspayConfigureJson: String by lazy {
    buildJsonObject {
        put("initPayload", SAMPLE_JUSPAY_INIT_PAYLOAD)
        put("tenantId", JsonNull)
    }.toPrettyJson()
}

internal fun formatJsonObject(value: String): String =
    demoJson.parseToJsonElement(value).jsonObject.toPrettyJson()

internal fun parseJuspayConfigure(value: String): Pair<JsonObject, String?> {
    val root = demoJson.parseToJsonElement(value).jsonObject
    val initPayload = root["initPayload"]?.jsonObject
        ?: error("The configure input must contain an initPayload object.")
    val tenantId = when (val value = root["tenantId"]) {
        null, JsonNull -> null
        is JsonPrimitive -> value.takeIf(JsonPrimitive::isString)?.content
            ?: error("tenantId must be a JSON string or null.")
        else -> error("tenantId must be a JSON string or null.")
    }
    return initPayload to tenantId
}

internal fun paymentOrderPreview(value: String): String = runCatching {
    demoJson.parseToJsonElement(value).jsonObject["payment_order_id"]
        ?.jsonPrimitive
        ?.contentOrNull
        ?: "No payment_order_id"
}.getOrElse { "Invalid JSON" }

internal fun configurePreview(value: String): String = runCatching {
    val tenantId = demoJson.parseToJsonElement(value).jsonObject["tenantId"]
    if (tenantId == null || tenantId is JsonNull) "tenantId: SDK default"
    else "tenantId: ${tenantId.jsonPrimitive.content}"
}.getOrElse { "Invalid JSON" }

internal fun GatewayStatusReport.toDemoJson(): String =
    demoJson.parseToJsonElement(toJson()).toPrettyJson()

internal fun List<UpiApp>.toDemoJson(): String =
    demoJson.encodeToString(ListSerializer(UpiApp.serializer()), this)

internal fun LokalPaymentEvent.toDemoJson(): String = buildJsonObject {
    put("operationId", operationId)
    put("paymentOrderId", paymentOrderId)
    put("gateway", gateway.code)
    put("event", event.toDemoJsonElement())
    metadata?.let { put("metadata", it) }
    resultBody()?.let { put("resultBody", it) }
}.toPrettyJson()

internal fun jsonString(value: String): String = JsonPrimitive(value).toString()

internal fun jsonError(message: String): String = buildJsonObject {
    put("error", message)
}.toPrettyJson()

private fun PaymentGatewayEvent.toDemoJsonElement(): JsonObject = when (this) {
    PaymentGatewayEvent.GatewayUi.Presented -> buildJsonObject { put("type", "ui_presented") }
    PaymentGatewayEvent.GatewayUi.Dismissed -> buildJsonObject { put("type", "ui_dismissed") }
    is PaymentGatewayEvent.PaymentResult.Success -> buildJsonObject {
        put("type", "success")
        put("gatewayData", gatewayData)
    }
    is PaymentGatewayEvent.PaymentResult.Cancelled -> buildJsonObject {
        put("type", "cancelled")
        put("reason", reason.name.lowercase())
    }
    is PaymentGatewayEvent.PaymentResult.Failure -> buildJsonObject {
        put("type", "failure")
        code?.let { put("code", it) }
        put("message", message)
        gatewayData?.let { put("gatewayData", it) }
    }
    is PaymentGatewayEvent.PaymentResult.Pending -> buildJsonObject {
        put("type", "pending")
        put("gatewayData", gatewayData)
    }
}

private fun JsonElement.toPrettyJson(): String =
    demoJson.encodeToString(JsonElement.serializer(), this)
