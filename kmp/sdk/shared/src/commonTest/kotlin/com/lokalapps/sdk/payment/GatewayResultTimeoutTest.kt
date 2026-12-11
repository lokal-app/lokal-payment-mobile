package com.lokalapps.sdk.payment

import com.lokalapps.sdk.payment.model.PaymentGatewayEvent
import com.lokalapps.sdk.payment.model.PaymentGatewayEvent.PaymentResult
import com.lokalapps.sdk.payment.testkit.assertNoNonFatals
import com.lokalapps.sdk.core.testkit.runSdkTest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * [GatewayResultScope.runUntilClosed]'s safety timeout: the only thing that ends a payment whose
 * gateway never reports, so it must fire, fire once, and never outlive a payment that ended normally.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class GatewayResultTimeoutTest {

    private val emptyConfig = JsonObject(emptyMap())

    /** A gateway flow whose start hands back its scope, so a test decides if and when it reports. */
    private fun gatewayFlow(onStart: (GatewayResultScope) -> Unit = {}, onCleanup: () -> Unit = {}) =
        gatewayCallbackFlow(emptyConfig, JsonObject.serializer()) {
            runUntilClosed(start = { onStart(this) }, cleanup = onCleanup)
        }

    @Test
    fun `a gateway that never reports is settled as pending when the timeout elapses`() = runSdkTest {
        var cleanups = 0
        val events = mutableListOf<PaymentGatewayEvent>()
        val collection = launch { gatewayFlow(onCleanup = { cleanups++ }).toList(events) }

        advanceTimeBy(GATEWAY_RESULT_TIMEOUT - 1.seconds)
        runCurrent()
        assertTrue(events.isEmpty(), "settled before the timeout: $events")
        assertFalse(collection.isCompleted)

        advanceTimeBy(1.seconds)
        runCurrent()
        assertEquals(listOf<PaymentGatewayEvent>(PaymentResult.Pending(emptyConfig)), events)
        assertEquals(1, cleanups)
        assertTrue(collection.isCompleted)
    }

    @Test
    fun `a gateway result after the timeout is dropped so the payment still has one final event`() = runSdkTest {
        lateinit var scope: GatewayResultScope
        val events = mutableListOf<PaymentGatewayEvent>()
        launch { gatewayFlow(onStart = { scope = it }).toList(events) }

        advanceTimeBy(GATEWAY_RESULT_TIMEOUT)
        runCurrent()
        scope.sendTerminal(PaymentResult.Success(emptyConfig))
        runCurrent()

        assertEquals(listOf<PaymentGatewayEvent>(PaymentResult.Pending(emptyConfig)), events)
    }

    @Test
    fun `a gateway result before the timeout ends the flow at once and the timeout never fires`() = runSdkTest { logger ->
        val result = PaymentResult.Success(emptyConfig)
        val events = mutableListOf<PaymentGatewayEvent>()
        val collection = launch { gatewayFlow(onStart = { it.sendTerminal(result) }).toList(events) }

        runCurrent()
        // Completed with no time passing: the pending timeout does not hold the flow open.
        assertTrue(collection.isCompleted)

        advanceTimeBy(GATEWAY_RESULT_TIMEOUT * 2)
        runCurrent()
        assertEquals(listOf<PaymentGatewayEvent>(result), events)
        logger.assertNoNonFatals()
    }
}
