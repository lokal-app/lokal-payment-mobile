package com.lokalapps.sdk.payment

import com.lokalapps.sdk.payment.model.AvailableGateway
import com.lokalapps.sdk.payment.model.GatewayMetadata
import com.lokalapps.sdk.payment.model.GatewayStatusReport
import com.lokalapps.sdk.payment.model.PaymentGateway
import com.lokalapps.sdk.payment.model.UnavailableGateway
import com.lokalapps.sdk.payment.upi.UpiAction
import com.lokalapps.sdk.payment.upi.UpiApp
import com.lokalapps.sdk.payment.upi.toJsonArray
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Holds what this SDK sends a backend to the shared fixture, which the React Native package's tests
 * hold its own copies of the same functions to. So a key changed on one side and not the other fails
 * on that side. The samples here and in index.test.js are the same values, written once in each
 * language. Host test only: it reads a file of the repository.
 */
class BackendJsonFixtureTest {
    private val fixture = Json.parseToJsonElement(fixtureFile().readText()).jsonObject

    @Test
    fun gatewayStatusReportToJsonIsTheFixture() {
        val report = GatewayStatusReport(
            paymentSdkVersion = "9.9.9",
            available = listOf(
                AvailableGateway(PaymentGateway.UPI_INTENT, GatewayMetadata("9.9.9", "none")),
                AvailableGateway(
                    PaymentGateway.JUSPAY,
                    GatewayMetadata("9.9.9", "1.2.3", mapOf("environment" to "sandbox", "clientName" to "demo_client")),
                ),
            ),
            unavailable = listOf(
                UnavailableGateway(
                    PaymentGateway.NATIVE_IAP,
                    "unsupported_platform",
                    "In-app purchase isn't supported on Android.",
                    GatewayMetadata("9.9.9", "unsupported"),
                ),
            ),
        )
        assertEquals(fixture.getValue("gateway_status_report"), Json.parseToJsonElement(report.toJson()))
    }

    @Test
    fun upiAppsToJsonArrayIsTheFixture() {
        val apps = listOf(
            UpiApp("Demo Pay", "com.example.demopay", null, listOf(UpiAction.PAY)),
            UpiApp("Sample UPI", null, "sampleupi://", listOf(UpiAction.PAY, UpiAction.MANDATE)),
        )
        assertEquals(fixture.getValue("upi_apps"), apps.toJsonArray())
    }

    // Gradle runs host tests from the module's folder; the fixture is beside the package, at the repository's root.
    private fun fixtureFile(): File {
        val relative = "react-native/lokal-payment-expo-sdk/test-fixtures/backend-json.json"
        return generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
            .map { File(it, relative) }
            .firstOrNull { it.isFile }
            ?: error("$relative not found above ${System.getProperty("user.dir")}")
    }
}
