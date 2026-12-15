package com.lokalapps.sdk.payment.juspay

import com.lokalapps.sdk.payment.model.GatewayReadiness
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * What `gatewayStatus()` says of Juspay, from its client's state. A failed initiate must not read
 * as ready: a backend offers Juspay from that report, and the payment would have nothing to run on.
 */
class JuspayReadinessTest {

    private class FakeClient(
        override val isInitialised: Boolean = false,
        override val initiateFailed: Boolean = false,
    ) : JuspayClient {
        override fun initiate(initPayload: JsonObject) = Unit
        override fun process(processPayload: JsonObject) = Unit
        override fun setResultListener(listener: JuspayResultListener?) = Unit
        override fun clearResultListener(listener: JuspayResultListener) = Unit
    }

    @Test
    fun `not ready before configure`() {
        assertEquals(
            GatewayReadiness.NotReady("juspay_not_initialized", NOT_INITIALIZED_MESSAGE),
            juspayReadiness(null),
        )
    }

    @Test
    fun `ready while an initiate is in flight so a payment can wait behind it`() {
        assertEquals(GatewayReadiness.Ready, juspayReadiness(FakeClient(isInitialised = false)))
    }

    @Test
    fun `ready once initiated`() {
        assertEquals(GatewayReadiness.Ready, juspayReadiness(FakeClient(isInitialised = true)))
    }

    @Test
    fun `not ready while the last initiate stands failed`() {
        assertEquals(
            GatewayReadiness.NotReady("juspay_initiate_failed", INITIATE_FAILED_MESSAGE),
            juspayReadiness(FakeClient(initiateFailed = true)),
        )
    }
}
