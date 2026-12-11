package com.lokalapps.sdk.payment

import com.lokalapps.sdk.payment.model.GatewayCapability
import com.lokalapps.sdk.payment.model.GatewayMetadata
import com.lokalapps.sdk.payment.model.LokalPaymentEvent
import com.lokalapps.sdk.payment.model.PaymentGateway
import com.lokalapps.sdk.payment.model.PaymentGatewayEvent
import com.lokalapps.sdk.payment.model.PaymentGatewayEvent.PaymentResult
import com.lokalapps.sdk.core.testkit.runSdkTest
import com.lokalapps.sdk.payment.testkit.assertSingleNonFatal
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

@OptIn(ExperimentalCoroutinesApi::class)
class LokalPaymentSdkTest {

    @Test
    fun `flow completion without a result dismisses presented UI and emits failure`() = runSdkTest { logger ->
        LokalPaymentSdk.register(
            object : PaymentGatewayHandler {
                override val gateway = PaymentGateway.WEB_CHECKOUT
                override val metadata = GatewayMetadata(
                    moduleVersion = "test",
                    vendorSdkVersion = "test",
                )
                override val capabilities = setOf(GatewayCapability.SELF_REPORTS_UI)

                override fun pay(gatewayConfig: JsonObject): Flow<PaymentGatewayEvent> =
                    flowOf(PaymentGatewayEvent.GatewayUi.Presented)
            },
        )

        val events = mutableListOf<LokalPaymentEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            LokalPaymentSdk.paymentEvents.take(3).toList(events)
        }

        val operationId = LokalPaymentSdk.pay(
            buildJsonObject {
                put("payment_order_id", "test-order")
                put("gateway_checkout", PaymentGateway.WEB_CHECKOUT.code)
                put("gateway_checkout_config", JsonObject(emptyMap()))
            },
        )
        advanceUntilIdle()

        assertEquals(3, events.size)
        assertEquals(listOf(operationId, operationId, operationId), events.map(LokalPaymentEvent::operationId))
        assertEquals(PaymentGatewayEvent.GatewayUi.Presented, events[0].event)
        assertEquals(PaymentGatewayEvent.GatewayUi.Dismissed, events[1].event)
        val failure = assertIs<PaymentResult.Failure>(events[2].event)
        assertEquals("gateway_flow_completed_without_result", failure.code)
        assertEquals("Gateway flow completed without a terminal PaymentResult.", failure.message)
        logger.assertSingleNonFatal("gateway_flow_completed_without_result")
    }
}
