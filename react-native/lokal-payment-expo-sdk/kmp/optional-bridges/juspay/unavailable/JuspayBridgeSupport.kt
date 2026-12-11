package com.lokalapps.sdk.payment.reactnative

/** Keeps the bridge contract stable when the optional Juspay artifact is absent. */
@Suppress("UNUSED_PARAMETER")
@Throws(Throwable::class)
fun bridgeConfigureJuspay(initPayloadJson: String, tenantId: String?): Nothing =
    error(
        "gateway_not_included: Juspay gateway not enabled — " +
            "add 'juspay' to the gateways config.",
    )
