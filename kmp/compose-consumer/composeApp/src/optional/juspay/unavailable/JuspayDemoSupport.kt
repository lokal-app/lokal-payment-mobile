package com.lokalapps.sdk.payment.demo

import kotlinx.serialization.json.JsonObject

/** Juspay is left out of this build: no client id was supplied when the demo was built. */
internal const val JUSPAY_INCLUDED = false

internal const val JUSPAY_IDLE_MESSAGE =
    "Juspay isn't in this build. Build the demo with a Juspay client id (-PjuspayClientId=<id>) to include it."

@Suppress("UNUSED_PARAMETER")
internal fun configureJuspaySdk(initPayload: JsonObject, tenantId: String): Nothing =
    error(JUSPAY_IDLE_MESSAGE)
