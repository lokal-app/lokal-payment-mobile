package com.lokalapps.sdk.payment.demo

import com.lokalapps.sdk.payment.model.LokalPaymentEvent
import com.lokalapps.sdk.payment.model.PaymentGatewayEvent
import com.lokalapps.sdk.payment.model.PaymentGatewayEvent.PaymentResult
import com.lokalapps.sdk.payment.upi.UpiApp

// Formats the UPI apps the SDK detected. Results are platform-shaped: Android
// yields real package names (dynamic PackageManager query), iOS yields URL
// schemes from a curated catalog (canOpenURL) — so we print whichever the
// UpiApp carries.
internal fun renderUpiApps(apps: List<UpiApp>): String {
    if (apps.isEmpty()) return "No UPI apps detected"
    return buildString {
        appendLine("Installed UPI apps (${apps.size}):")
        apps.forEach { app ->
            val id = app.packageName ?: app.urlScheme ?: "—"
            appendLine("• ${app.displayName}  [$id]")
        }
    }.trimEnd()
}

// Dumps whatever the SDK hands back on its global paymentEvents flow: a LokalPaymentEvent
// wrapping either an interim "gateway has taken over its own UI" heads-up or a
// terminal PaymentResult, plus the routing gateway and the host's metadata echo.
internal fun render(event: LokalPaymentEvent): String {
    val header = "payment_order_id = ${event.paymentOrderId}\ngateway = ${event.gateway}"
    val body = when (val ev = event.event) {
        PaymentGatewayEvent.GatewayUi.Presented -> "UI presented"
        PaymentGatewayEvent.GatewayUi.Dismissed -> "UI dismissed"
        is PaymentResult -> renderResult(ev)
    }
    // Echoed straight back from the order's metadata — the host set it (see
    // pay), the SDK carried it through untouched.
    val meta = event.metadata?.let { "\nmetadata = $it" } ?: ""
    return "$header\n$body$meta"
}

private fun renderResult(result: PaymentResult): String = when (result) {
    is PaymentResult.Success -> """
        Success
        gatewayData = ${result.gatewayData}
    """.trimIndent()

    is PaymentResult.Cancelled -> """
        Cancelled
        reason = ${result.reason}
    """.trimIndent()

    is PaymentResult.Failure -> """
        Failure
        code    = ${result.code ?: "—"}
        message = ${result.message}
    """.trimIndent()

    is PaymentResult.Pending -> """
        Pending (verify with backend)
        gatewayData = ${result.gatewayData}
    """.trimIndent()
}
