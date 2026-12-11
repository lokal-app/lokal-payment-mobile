package com.lokalapps.sdk.payment.testkit

import com.lokalapps.sdk.core.testkit.RecordingLogger
import com.lokalapps.sdk.core.testkit.RecordingLogger.Entry
import com.lokalapps.sdk.core.testkit.RecordingLogger.Level
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/*
 * Payment-specific assertions over Core's [RecordingLogger].
 *
 * These matter more here than in a typical codebase: LokalPaymentSDK deliberately
 * **reports rather than throws** on contract violations — a duplicate terminal result, an
 * unparseable `gateway_checkout_config`, gateway cleanup that fails, a flow that completes with no
 * terminal event. Those paths are the SDK's safety net, they are invisible to a caller,
 * and asserting on the recorded diagnostics is the only way to prove they fire. Install
 * the logger with `runSdkTest`, which also restores the previous one afterwards.
 */

/** Only the [Level.NON_FATAL] entries — the SDK's contract-violation reports. */
val RecordingLogger.nonFatals: List<Entry> get() = entries.filter { it.level == Level.NON_FATAL }

/** Only the [Level.ERROR] entries. */
val RecordingLogger.errors: List<Entry> get() = entries.filter { it.level == Level.ERROR }

/**
 * Asserts exactly one non-fatal was reported carrying `extras["code"] == `[code], and
 * returns it. The SDK's stable diagnostic codes (`bad_gateway_config`,
 * `duplicate_terminal_result`, `gateway_cleanup_failed`,
 * `terminal_delivery_failed`, `gateway_flow_completed_without_result`) are all
 * reported this way, and "exactly one" is usually the point — a duplicate report is
 * as wrong as a missing one.
 */
fun RecordingLogger.assertSingleNonFatal(code: String): Entry {
    val matching = nonFatals.filter { it.extras["code"] == code }
    if (matching.size != 1) {
        fail(
            "Expected exactly 1 non-fatal with code=\"$code\", found ${matching.size}." +
                describeNonFatals(),
        )
    }
    return matching.single()
}

/** Asserts no non-fatal was reported at all — nothing violated a contract. */
fun RecordingLogger.assertNoNonFatals() {
    if (nonFatals.isNotEmpty()) {
        fail("Expected no non-fatals, found ${nonFatals.size}." + describeNonFatals())
    }
}

/**
 * Asserts [secret] appears in **nothing** that was logged — no message, no extra value.
 *
 * For the deliberate confidentiality boundaries in the SDK. `GatewayResultScope`'s
 * undeliverable-terminal path carries an explicit comment that the result must not be
 * logged there, because `gatewayData` can hold signatures and transaction references;
 * this is what enforces that rule. Note this is narrower than the SDK's general rule, which
 * *intends* full payloads to reach a host-installed logger — use this only for the paths
 * documented as redacted.
 */
fun RecordingLogger.assertNothingLogged(secret: String) {
    val leaked = entries.filter { entry ->
        secret in entry.message ||
            entry.tag?.contains(secret) == true ||
            entry.extras.values.any { secret in it } ||
            entry.throwable?.containsSecret(secret) == true
    }
    assertTrue(
        leaked.isEmpty(),
        "Expected \"$secret\" never to be logged, but ${leaked.size} entry/entries " +
            "contained it: ${leaked.joinToString { "${it.level}: ${it.message}" }}",
    )
}

/** Asserts the total number of recorded entries, for tests pinning log volume. */
fun RecordingLogger.assertEntryCount(expected: Int) =
    assertEquals(expected, entries.size, "Recorded entries: ${entries.map { it.level }}")

private fun RecordingLogger.describeNonFatals(): String =
    if (nonFatals.isEmpty()) {
        " No non-fatals were recorded at all."
    } else {
        nonFatals.joinToString(prefix = " Recorded non-fatals: ") { entry ->
            "[code=${entry.extras["code"]}, message=${entry.message}]"
        }
    }

private fun Throwable.containsSecret(secret: String): Boolean {
    var current: Throwable? = this
    while (current != null) {
        if (current.message?.contains(secret) == true) return true
        current = current.cause
    }
    return false
}
