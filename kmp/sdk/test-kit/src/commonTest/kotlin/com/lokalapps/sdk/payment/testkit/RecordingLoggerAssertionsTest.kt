package com.lokalapps.sdk.payment.testkit

import com.lokalapps.sdk.core.testkit.RecordingLogger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Self-tests for the Payment assertions over Core's [RecordingLogger]. Worth having despite
 * being test-infrastructure: every module asserts the SDK's report-don't-throw diagnostics
 * through these, so a false-positive assertion here would silently weaken all of them.
 */
class RecordingLoggerAssertionsTest {

    @Test
    fun `errors and nonFatals select only their level`() {
        val logger = RecordingLogger()
        val cause = IllegalStateException("boom")
        logger.d { "chatter" }
        logger.e(throwable = cause, tag = "some_tag") { "error" }
        logger.nonFatal(IllegalStateException("bad"), mapOf("code" to "a_code")) { "non-fatal" }

        val error = logger.errors.single()
        assertEquals(cause, error.throwable)
        assertEquals("some_tag", error.tag)
        assertEquals(listOf("non-fatal"), logger.nonFatals.map { it.message })
    }

    @Test
    fun `assertSingleNonFatal returns the matching entry`() {
        val logger = RecordingLogger()
        logger.nonFatal(IllegalStateException("bad"), mapOf("code" to "wanted")) { "message" }
        logger.nonFatal(IllegalStateException("other"), mapOf("code" to "unwanted")) { "other" }

        val entry = logger.assertSingleNonFatal("wanted")

        assertEquals("message", entry.message)
    }

    @Test
    fun `assertSingleNonFatal fails when the code was never reported`() {
        val logger = RecordingLogger()
        logger.nonFatal(IllegalStateException("other"), mapOf("code" to "unwanted")) { "other" }

        val failure = assertFailsWith<AssertionError> { logger.assertSingleNonFatal("wanted") }

        // The message must name what was actually recorded, or a red test tells you nothing.
        assertTrue("unwanted" in (failure.message ?: ""), "Unhelpful failure: ${failure.message}")
    }

    @Test
    fun `assertSingleNonFatal fails when the same code was reported twice`() {
        val logger = RecordingLogger()
        repeat(2) { logger.nonFatal(IllegalStateException("bad"), mapOf("code" to "twice")) { "m" } }

        assertFailsWith<AssertionError> { logger.assertSingleNonFatal("twice") }
    }

    @Test
    fun `assertNoNonFatals ignores other levels but catches a non-fatal`() {
        val logger = RecordingLogger()
        logger.d { "chatter" }
        logger.e(throwable = null, tag = null) { "an error is not a non-fatal" }
        logger.assertNoNonFatals()

        logger.nonFatal(IllegalStateException("bad"), mapOf("code" to "c")) { "m" }
        assertFailsWith<AssertionError> { logger.assertNoNonFatals() }
    }

    @Test
    fun `assertNothingLogged catches a secret leaked in a message or an extra`() {
        val inMessage = RecordingLogger()
        inMessage.d { "signature=sig_abc123" }
        assertFailsWith<AssertionError> { inMessage.assertNothingLogged("sig_abc123") }

        val inExtra = RecordingLogger()
        inExtra.nonFatal(IllegalStateException("x"), mapOf("blob" to "sig_abc123")) { "clean" }
        assertFailsWith<AssertionError> { inExtra.assertNothingLogged("sig_abc123") }

        val inTag = RecordingLogger()
        inTag.e(throwable = null, tag = "signature=sig_abc123") { "clean" }
        assertFailsWith<AssertionError> { inTag.assertNothingLogged("sig_abc123") }

        val inThrowable = RecordingLogger()
        inThrowable.e(throwable = IllegalStateException("outer", IllegalArgumentException("sig_abc123"))) { "clean" }
        assertFailsWith<AssertionError> { inThrowable.assertNothingLogged("sig_abc123") }

        val clean = RecordingLogger()
        clean.d { "terminal result could not be delivered" }
        clean.assertNothingLogged("sig_abc123")
    }

    @Test
    fun `assertEntryCount counts every level`() {
        val logger = RecordingLogger()
        logger.d { "one" }
        logger.nonFatal(IllegalStateException("x"), mapOf("code" to "c")) { "two" }

        logger.assertEntryCount(2)
        assertFailsWith<AssertionError> { logger.assertEntryCount(1) }
    }
}
