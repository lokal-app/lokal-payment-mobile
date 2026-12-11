package com.lokalapps.sdk.payment.demo

import com.lokalapps.sdk.payment.model.AvailableGateway
import com.lokalapps.sdk.payment.model.GatewayMetadata
import com.lokalapps.sdk.payment.model.GatewayStatusReport
import com.lokalapps.sdk.payment.model.PaymentGateway

internal fun previewGatewayReport(): GatewayStatusReport = GatewayStatusReport(
    paymentSdkVersion = "0.0.1",
    available = listOf(
        AvailableGateway(
            gateway = PaymentGateway.RAZORPAY_CHECKOUT,
            metadata = GatewayMetadata(
                moduleVersion = "0.0.1",
                vendorSdkVersion = "1.6.40",
            ),
        ),
    ),
    unavailable = emptyList(),
)

internal fun previewTestDataItem(modified: Boolean = false): TestDataItem {
    val defaultValue = SAMPLE_CREATE_ORDER_RESPONSE
    return TestDataItem(
        key = paymentOrderKey(PaymentGateway.RAZORPAY_CHECKOUT),
        gateway = PaymentGateway.RAZORPAY_CHECKOUT,
        group = "Payment orders",
        title = "Razorpay Checkout",
        subtitle = "Test checkout",
        preview = "LKL-RZP-183452",
        value = if (modified) "$defaultValue\n" else defaultValue,
        defaultValue = defaultValue,
        status = gatewayUiStatus(previewGatewayReport(), PaymentGateway.RAZORPAY_CHECKOUT),
    )
}

internal fun previewTestDataItems(): List<TestDataItem> = listOf(
    TestDataItem(
        key = JUSPAY_CONFIGURE_KEY,
        group = "SDK configuration",
        title = "Juspay initialization",
        subtitle = "initPayload and tenantId",
        preview = "tenantId: SDK default",
        value = defaultJuspayConfigureJson,
        defaultValue = defaultJuspayConfigureJson,
        status = gatewayUiStatus(null, PaymentGateway.JUSPAY),
    ),
    previewTestDataItem(modified = true),
)
