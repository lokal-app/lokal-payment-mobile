package com.lokalapps.sdk.payment.juspay

import com.lokalapps.sdk.payment.gatewayCallbackFlow
import com.lokalapps.sdk.payment.model.PaymentGatewayEvent
import com.lokalapps.sdk.payment.model.PaymentGatewayEvent.PaymentResult
import com.lokalapps.sdk.core.testkit.runSdkTest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * What a pay() makes of its [JuspayResultListener] callbacks. The teardown callback is the one that
 * matters most: it is the only final event a payment gets when HyperSDK is terminated under it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class JuspayResultListenerTest {

    private val emptyConfig = JsonObject(emptyMap())

    private fun charged() = buildJsonObject {
        put("payload", buildJsonObject { put("status", "charged") })
    }

    /** A gateway flow that installs the real listener and hands it to the test to drive. */
    private fun listenerFlow(onListener: (JuspayResultListener) -> Unit) =
        gatewayCallbackFlow(emptyConfig, JsonObject.serializer()) {
            runUntilClosed(start = { onListener(juspayResultListener()) }, cleanup = {})
        }

    @Test
    fun `a teardown mid-payment ends the payment with one pending event and no gateway data`() = runSdkTest {
        lateinit var listener: JuspayResultListener
        val events = mutableListOf<PaymentGatewayEvent>()
        val collection = launch { listenerFlow { listener = it }.toList(events) }
        runCurrent()

        listener.onTornDown()
        runCurrent()

        assertEquals(listOf<PaymentGatewayEvent>(PaymentResult.Pending(emptyConfig)), events)
        assertTrue(collection.isCompleted)
    }

    @Test
    fun `a result arriving after a teardown is dropped`() = runSdkTest {
        lateinit var listener: JuspayResultListener
        val events = mutableListOf<PaymentGatewayEvent>()
        launch { listenerFlow { listener = it }.toList(events) }
        runCurrent()

        listener.onTornDown()
        listener.onResult(charged())
        runCurrent()

        assertEquals(listOf<PaymentGatewayEvent>(PaymentResult.Pending(emptyConfig)), events)
    }

    @Test
    fun `a teardown after the result of the payment changes nothing`() = runSdkTest {
        lateinit var listener: JuspayResultListener
        val events = mutableListOf<PaymentGatewayEvent>()
        launch { listenerFlow { listener = it }.toList(events) }
        runCurrent()

        val result = charged()
        listener.onResult(result)
        listener.onTornDown()
        runCurrent()

        assertEquals(listOf<PaymentGatewayEvent>(PaymentResult.Success(result)), events)
    }
}
