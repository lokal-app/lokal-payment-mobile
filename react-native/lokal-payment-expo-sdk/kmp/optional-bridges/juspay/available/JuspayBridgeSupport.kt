package com.lokalapps.sdk.payment.reactnative

import com.lokalapps.sdk.payment.juspay.JuspaySdk
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/** Stable bridge facade over the optional Juspay artifact. */
@Throws(Throwable::class)
fun bridgeConfigureJuspay(initPayloadJson: String, tenantId: String?) {
    val initPayload = Json.parseToJsonElement(initPayloadJson).jsonObject
    if (tenantId == null) {
        JuspaySdk.configure(initPayload)
    } else {
        JuspaySdk.configure(initPayload, tenantId)
    }
}
