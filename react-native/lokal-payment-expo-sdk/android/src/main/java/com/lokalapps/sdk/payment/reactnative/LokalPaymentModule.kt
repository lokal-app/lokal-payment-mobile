package com.lokalapps.sdk.payment.reactnative

import com.lokalapps.sdk.payment.LokalPaymentSdk
import com.lokalapps.sdk.payment.ThrowsInvalidPaymentOrder
import com.lokalapps.sdk.payment.model.AvailableGateway
import com.lokalapps.sdk.payment.model.GatewayMetadata
import com.lokalapps.sdk.payment.model.GatewayStatusReport
import com.lokalapps.sdk.payment.model.InvalidPaymentOrderJsonException
import com.lokalapps.sdk.payment.model.LokalPaymentEvent
import com.lokalapps.sdk.payment.model.PaymentGatewayEvent
import com.lokalapps.sdk.payment.model.UnavailableGateway
import com.lokalapps.sdk.payment.upi.UpiApp
import com.lokalapps.sdk.payment.upi.iconFileUri
import com.lokalapps.sdk.payment.upi.toJsonArray
import com.lokalapps.sdk.core.reactnative.json.toBridgeMap
import expo.modules.kotlin.exception.CodedException
import expo.modules.kotlin.functions.Queues
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition
import expo.modules.kotlin.records.Field
import expo.modules.kotlin.records.Record
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

private const val MODULE_NAME = "LokalPayment"
private const val PAYMENT_EVENT_NAME = "onPaymentEvent"

private class GatewayMetadataRecord : Record {
    @Field var moduleVersion: String = ""
    @Field var vendorSdkVersion: String = ""
    @Field var extras: Map<String, String> = emptyMap()
}

private class AvailableGatewayRecord : Record {
    @Field var gateway: String = ""
    @Field var metadata: GatewayMetadataRecord = GatewayMetadataRecord()
}

private class UnavailableGatewayRecord : Record {
    @Field var gateway: String = ""
    @Field var reasonCode: String = ""
    @Field var reasonMessage: String = ""
    @Field var metadata: GatewayMetadataRecord = GatewayMetadataRecord()
}

private class GatewayStatusReportRecord : Record {
    @Field var paymentSdkVersion: String = ""
    @Field var available: List<AvailableGatewayRecord> = emptyList()
    @Field var unavailable: List<UnavailableGatewayRecord> = emptyList()
}

private class UpiAppRecord : Record {
    @Field var displayName: String = ""
    @Field var packageName: String? = null
    @Field var urlScheme: String? = null
    @Field var supports: List<String> = emptyList()
}

private class PaymentGatewayEventRecord : Record {
    @Field var type: String = ""
    @Field var gatewayData: Map<String, Any?>? = null
    @Field var reason: String? = null
    @Field var code: String? = null
    @Field var message: String? = null
}

private class LokalPaymentEventRecord : Record {
    @Field var operationId: String = ""
    @Field var paymentOrderId: String = ""
    @Field var gateway: String = ""
    @Field var event: PaymentGatewayEventRecord = PaymentGatewayEventRecord()
    @Field var metadata: Map<String, Any?>? = null
    @Field var resultBody: Map<String, Any?>? = null
}

private class InvalidPaymentOrderException(message: String, cause: Throwable? = null) :
    CodedException("invalid_payment_order", message, cause)

class LokalPaymentModule : Module() {
    private val moduleScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var paymentEventJob: Job? = null

    @OptIn(ThrowsInvalidPaymentOrder::class)
    override fun definition() = ModuleDefinition {
        Name(MODULE_NAME)
        Events(PAYMENT_EVENT_NAME)

        OnStartObserving(PAYMENT_EVENT_NAME) {
            if (paymentEventJob?.isActive == true) return@OnStartObserving
            paymentEventJob = moduleScope.launch {
                LokalPaymentSdk.paymentEvents.collect { event ->
                    appContext.eventEmitter(this@LokalPaymentModule)
                        ?.emit(PAYMENT_EVENT_NAME, event.toBridgeRecord())
                }
            }
        }

        OnStopObserving(PAYMENT_EVENT_NAME) {
            stopPaymentEventObservation()
        }

        OnDestroy {
            stopPaymentEventObservation()
            moduleScope.cancel()
        }

        AsyncFunction("pay") { orderJson: String ->
            // The backend's payment-order object as JSON text, exactly as JS received it; the SDK
            // validates the envelope and throws on a contract violation.
            try {
                LokalPaymentSdk.pay(orderJson = orderJson)
            } catch (error: InvalidPaymentOrderJsonException) {
                // Only this one is a bad order. Anything else is a fault in the SDK, and Expo rejects with it as it is.
                throw InvalidPaymentOrderException(
                    error.message ?: "Invalid payment order.",
                    error,
                )
            }
        }

        AsyncFunction("gatewayStatus") {
            LokalPaymentSdk.gatewayStatus().toBridgeRecord()
        }

        AsyncFunction("installedUpiApps") {
            LokalPaymentSdk.installedUpiApps().map(UpiApp::toBridgeRecord)
        }

        // What goes to the backend, as the SDK's own JSON text: the package's JS parses it and maps no key.
        AsyncFunction("gatewayStatusJson") {
            LokalPaymentSdk.gatewayStatus().toJson()
        }

        AsyncFunction("installedUpiAppsJson") {
            LokalPaymentSdk.installedUpiApps().toJsonArray().toString()
        }

        // An image can't cross the bridge, so what crosses is the address of one: the SDK writes the icon to the
        // app's cache and gives the file's URI. The app is made from the entry JS sent and isn't looked up among
        // the installed ones again: the SDK itself gives an icon only for a package that is a UPI app. What the
        // app supports has no part in finding its icon, so it doesn't cross and is left empty.
        AsyncFunction("upiAppIcon") { displayName: String, packageName: String?, urlScheme: String? ->
            UpiApp(displayName = displayName, packageName = packageName, urlScheme = urlScheme, supports = emptyList())
                .iconFileUri()
        }

        AsyncFunction("juspayConfigure") { initPayloadJson: String, tenantId: String? ->
            invokeJuspayConfigure(initPayloadJson, tenantId)
        }.runOnQueue(Queues.MAIN)
    }

    private fun stopPaymentEventObservation() {
        paymentEventJob?.cancel()
        paymentEventJob = null
    }

}

private fun GatewayMetadata.toBridgeRecord() = GatewayMetadataRecord().also { record ->
    record.moduleVersion = moduleVersion
    record.vendorSdkVersion = vendorSdkVersion
    record.extras = extras
}

private fun AvailableGateway.toBridgeRecord() = AvailableGatewayRecord().also { record ->
    record.gateway = gateway.code
    record.metadata = metadata.toBridgeRecord()
}

private fun UnavailableGateway.toBridgeRecord() = UnavailableGatewayRecord().also { record ->
    record.gateway = gateway.code
    record.reasonCode = reasonCode
    record.reasonMessage = reasonMessage
    record.metadata = metadata.toBridgeRecord()
}

private fun GatewayStatusReport.toBridgeRecord() = GatewayStatusReportRecord().also { record ->
    record.paymentSdkVersion = paymentSdkVersion
    record.available = available.map(AvailableGateway::toBridgeRecord)
    record.unavailable = unavailable.map(UnavailableGateway::toBridgeRecord)
}

private fun UpiApp.toBridgeRecord() = UpiAppRecord().also { record ->
    record.displayName = displayName
    record.packageName = packageName
    record.urlScheme = urlScheme
    record.supports = supports.map { it.host }
}

private fun LokalPaymentEvent.toBridgeRecord() = LokalPaymentEventRecord().also { record ->
    record.operationId = operationId
    record.paymentOrderId = paymentOrderId
    record.gateway = gateway.code
    record.event = event.toBridgeRecord()
    record.metadata = metadata?.toBridgeMap()
    record.resultBody = resultBody()?.toBridgeMap()
}

private fun PaymentGatewayEvent.toBridgeRecord() = PaymentGatewayEventRecord().also { record ->
    when (this) {
        PaymentGatewayEvent.GatewayUi.Presented -> {
            record.type = "ui_presented"
        }
        PaymentGatewayEvent.GatewayUi.Dismissed -> {
            record.type = "ui_dismissed"
        }
        is PaymentGatewayEvent.PaymentResult.Success -> {
            record.type = "success"
            record.gatewayData = gatewayData.toBridgeMap()
        }
        is PaymentGatewayEvent.PaymentResult.Cancelled -> {
            record.type = "cancelled"
            record.reason = reason.name.lowercase()
        }
        is PaymentGatewayEvent.PaymentResult.Failure -> {
            record.type = "failure"
            record.code = code
            record.message = message
            record.gatewayData = gatewayData?.toBridgeMap()
        }
        is PaymentGatewayEvent.PaymentResult.Pending -> {
            record.type = "pending"
            record.gatewayData = gatewayData.toBridgeMap()
        }
    }
}
