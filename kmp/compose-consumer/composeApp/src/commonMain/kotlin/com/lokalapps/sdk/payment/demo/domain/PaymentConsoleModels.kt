package com.lokalapps.sdk.payment.demo

import com.lokalapps.sdk.payment.model.GatewayStatusReport
import com.lokalapps.sdk.payment.model.PaymentGateway
import com.lokalapps.sdk.payment.model.PaymentGatewayEvent

internal data class PaymentDemo(
    val gateway: PaymentGateway,
    val sampleResponse: String,
    val mark: String,
    val name: String,
    val mode: String,
    val description: String,
    val warning: String? = null,
    val action: String,
)

internal val paymentDemos = listOf(
    PaymentDemo(
        gateway = PaymentGateway.RAZORPAY_CHECKOUT,
        sampleResponse = SAMPLE_CREATE_ORDER_RESPONSE,
        mark = "R",
        name = "Razorpay Checkout",
        mode = "Test checkout",
        description = "Hosted Razorpay sheet with card, UPI, netbanking, wallet and EMI methods.",
        warning = "The key and order are placeholders; paste a create-order response from your own test account.",
        action = "Open checkout",
    ),
    PaymentDemo(
        gateway = PaymentGateway.JUSPAY,
        sampleResponse = SAMPLE_JUSPAY_CREATE_ORDER_RESPONSE,
        mark = "J",
        name = "Juspay HyperSDK",
        mode = "Sandbox",
        description = "Runs the selected Juspay payment page after its one-time SDK initialization.",
        warning = "Needs a Juspay client ID when the demo is built (-PjuspayClientId); without one Juspay is left out of the build. " +
            "Before “Configure Juspay”, replace clientId and merchantId in the configure input with your own. " +
            "Paste a fresh sandbox create-order response before payment; the token here is a placeholder.",
        action = "Open Juspay",
    ),
    PaymentDemo(
        gateway = PaymentGateway.RAZORPAY_CUSTOM_UI,
        sampleResponse = SAMPLE_UPI_INTENT_CREATE_ORDER_RESPONSE,
        mark = "RU",
        name = "Razorpay Custom UI",
        mode = "Android · test key",
        description = "Exercises the Android UPI-intent-style custom UI integration.",
        warning = "The key and order are placeholders; paste an order from your own test account.",
        action = "Test custom UI",
    ),
    PaymentDemo(
        gateway = PaymentGateway.UPI_INTENT,
        sampleResponse = SAMPLE_GENERIC_UPI_INTENT_CREATE_ORDER_RESPONSE,
        mark = "U",
        name = "UPI Intent",
        mode = "Placeholder mandate",
        description = "Opens the SDK app chooser with a made-up AutoPay mandate deep link.",
        warning = "The mandate is made up; the target UPI app will reject it.",
        action = "Choose UPI app",
    ),
    PaymentDemo(
        gateway = PaymentGateway.WEB_CHECKOUT,
        sampleResponse = SAMPLE_WEB_CHECKOUT_CREATE_ORDER_RESPONSE,
        mark = "W",
        name = "Web Checkout",
        mode = "Placeholder URL",
        description = "Exercises the SDK WebView presentation and result callback pipeline.",
        warning = "The URL is a placeholder and will not load; paste a hosted-checkout URL from your backend.",
        action = "Open WebView",
    ),
    PaymentDemo(
        gateway = PaymentGateway.NATIVE_IAP,
        sampleResponse = SAMPLE_NATIVE_IAP_CREATE_ORDER_RESPONSE,
        mark = "I",
        name = "Native IAP",
        mode = "iOS · StoreKit 2",
        description = "Calls the native in-app purchase gateway using a placeholder product identifier.",
        warning = "The product is not registered in App Store Connect, so “Product not found” is expected.",
        action = "Test StoreKit",
    ),
)

internal enum class LoadState { Idle, Loading, Loaded, Failed }
internal enum class JuspayState { Idle, Configuring, Ready, Failed }
internal enum class StatusTone { Ready, Unavailable, Unknown }

internal data class GatewayUiStatus(
    val label: String,
    val tone: StatusTone,
    val detail: String,
)

internal data class CurrentOperation(
    val gateway: String,
    val id: String?,
    val state: String,
    val request: String,
    val error: String? = null,
)

internal data class TestDataItem(
    val key: String,
    val gateway: PaymentGateway? = null,
    val group: String,
    val title: String,
    val subtitle: String,
    val preview: String,
    val value: String,
    val defaultValue: String,
    val status: GatewayUiStatus,
) {
    val modified: Boolean
        get() = value != defaultValue
}

internal data class DemoLog(
    val level: String,
    val message: String,
    val tag: String = "payment-sdk",
    val detail: String? = null,
    val receivedAt: String,
)

internal val JuspayState.label: String
    get() = name.lowercase()

internal fun gatewayUiStatus(
    report: GatewayStatusReport?,
    gateway: PaymentGateway,
): GatewayUiStatus {
    report?.available?.firstOrNull { it.gateway == gateway }?.let { available ->
        return GatewayUiStatus(
            label = "Ready",
            tone = StatusTone.Ready,
            detail = "module ${available.metadata.moduleVersion} · vendor ${available.metadata.vendorSdkVersion}",
        )
    }
    report?.unavailable?.firstOrNull { it.gateway == gateway }?.let { unavailable ->
        return GatewayUiStatus(
            label = "Unavailable",
            tone = StatusTone.Unavailable,
            detail = unavailable.reasonMessage,
        )
    }
    return GatewayUiStatus(
        label = "Not reported",
        tone = StatusTone.Unknown,
        detail = "The gateway module has not registered on this platform.",
    )
}

internal fun PaymentGatewayEvent.eventLabel(): String = when (this) {
    PaymentGatewayEvent.GatewayUi.Presented -> "ui_presented"
    PaymentGatewayEvent.GatewayUi.Dismissed -> "ui_dismissed"
    is PaymentGatewayEvent.PaymentResult.Success -> "success"
    is PaymentGatewayEvent.PaymentResult.Cancelled -> "cancelled"
    is PaymentGatewayEvent.PaymentResult.Failure -> "failure"
    is PaymentGatewayEvent.PaymentResult.Pending -> "pending"
}

internal fun describeError(error: Throwable): String =
    error.message?.takeIf(String::isNotBlank) ?: error::class.simpleName ?: "Unknown error"
