package com.lokalapps.sdk.payment.upi

import com.lokalapps.sdk.payment.json.lenientJson
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.encodeToJsonElement
import kotlin.test.Test
import kotlin.test.assertEquals

class UpiAppSerializationTest {

    @Test
    fun `installed apps encode as a top-level snake-case array`() {
        val apps = listOf(
            UpiApp(
                displayName = "Google Pay",
                packageName = "com.google.android.apps.nbu.paisa.user",
                urlScheme = null,
                supports = listOf(UpiAction.PAY),
            ),
            UpiApp(
                displayName = "PhonePe",
                packageName = "com.phonepe.app",
                urlScheme = null,
                supports = listOf(UpiAction.PAY),
            ),
        )

        val json = lenientJson.encodeToString(apps)

        assertEquals(
            """[{"display_name":"Google Pay","package_name":"com.google.android.apps.nbu.paisa.user","url_scheme":null,"supports":["pay"]},{"display_name":"PhonePe","package_name":"com.phonepe.app","url_scheme":null,"supports":["pay"]}]""",
            json,
        )
    }

    @Test
    fun `toJsonArray matches the encoded list`() {
        val apps = listOf(
            UpiApp(
                displayName = "Google Pay",
                packageName = null,
                urlScheme = "tez://upi/",
                supports = listOf(UpiAction.PAY, UpiAction.MANDATE),
            ),
            UpiApp(
                displayName = "Amazon Pay",
                packageName = null,
                urlScheme = "amazonpay://",
                supports = listOf(UpiAction.PAY),
            ),
        )

        assertEquals(lenientJson.encodeToJsonElement(apps), apps.toJsonArray())
    }

    @Test
    fun `toJsonArray of no apps is an empty array`() {
        assertEquals(JsonArray(emptyList()), emptyList<UpiApp>().toJsonArray())
    }
}
