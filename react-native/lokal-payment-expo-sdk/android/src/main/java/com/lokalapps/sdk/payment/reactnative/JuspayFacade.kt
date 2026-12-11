package com.lokalapps.sdk.payment.reactnative

import expo.modules.kotlin.exception.CodedException

private class GatewayNotIncludedException : CodedException(
    "gateway_not_included",
    "Juspay gateway not enabled — add 'juspay' to the gateways config.",
    null,
)

internal fun invokeJuspayConfigure(initPayloadJson: String, tenantId: String?) {
    try {
        bridgeConfigureJuspay(initPayloadJson, tenantId)
    } catch (error: IllegalStateException) {
        if (error.message?.startsWith("gateway_not_included:") == true) {
            throw GatewayNotIncludedException()
        }
        throw error
    }
}
