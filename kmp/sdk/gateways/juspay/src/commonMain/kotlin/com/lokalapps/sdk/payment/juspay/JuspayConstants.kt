package com.lokalapps.sdk.payment.juspay

import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * How long a client waits for HyperSDK's `initiate_result` before it treats the initiate as
 * failed. HyperSDK can go silent, with no result at all, on an init payload it can't use; without
 * this a payment queued behind that initiate would wait for it for ever. A failed initiate, by
 * this wait or by HyperSDK's own result, ends with the engine terminated: HyperSDK takes one
 * initiate per instance until it is terminated (its error `JP_017`), so the retry needs a new one.
 */
internal val INITIATE_TIMEOUT: Duration = 30.seconds

/** Event names on HyperSDK's onEvent/callback stream. */
internal object JuspayEvents {
    const val INITIATE_RESULT = "initiate_result"
    const val HIDE_LOADER = "hide_loader"
    const val PROCESS_RESULT = "process_result"
}

/** Payment statuses inside a process_result event, classified using Juspay's documented semantics. */
internal enum class JuspayStatus(val wire: String) {
    CHARGED("charged"),
    AUTHORIZING("authorizing"),
    PENDING_VBV("pending_vbv"),
    BACKPRESSED("backpressed"),
    USER_ABORTED("user_aborted");

    companion object {
        /** Case-insensitive lookup; null = status we don't recognize. */
        fun fromWire(raw: String): JuspayStatus? =
            entries.firstOrNull { it.wire.equals(raw, ignoreCase = true) }
    }
}
