package com.lokalapps.sdk.payment.demo

import com.lokalapps.sdk.payment.juspay.JuspaySdk
import kotlinx.serialization.json.JsonObject

/** Juspay is in this build: a client id was supplied when the demo was built. */
internal const val JUSPAY_INCLUDED = true

internal const val JUSPAY_IDLE_MESSAGE = "Tap “Configure Juspay” before opening a Juspay payment."

internal fun configureJuspaySdk(initPayload: JsonObject, tenantId: String) =
    JuspaySdk.configure(initPayload, tenantId)
