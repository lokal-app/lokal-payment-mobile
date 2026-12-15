package com.lokalapps.sdk.payment.juspay

import android.app.Activity
import androidx.activity.OnBackPressedCallback
import androidx.fragment.app.FragmentActivity
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.Menu
import android.view.Window
import androidx.annotation.RequiresApi
import com.lokalapps.sdk.payment.json.lenientJson
import com.lokalapps.sdk.payment.json.toOrgJson
import com.lokalapps.sdk.core.app.ActivityListener
import com.lokalapps.sdk.core.app.HostApp
import com.lokalapps.sdk.core.logging.Log
import `in`.juspay.hyperinteg.HyperServiceHolder
import `in`.juspay.hypersdk.data.JuspayResponseHandler
import `in`.juspay.hypersdk.ui.HyperPaymentsCallbackAdapter
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.json.JSONObject
import java.lang.ref.WeakReference

internal actual fun createJuspayClient(tenantId: String): JuspayClient = AndroidJuspayClient()

/**
 * A [HyperServiceHolder] built lazily against whichever Activity
 * [HostApp] currently reports, and REBUILT whenever that Activity
 * changes or dies — holders are cheap wrappers (the real HyperServices
 * engine is a static inside HyperServiceHolder, created once and kept warm
 * across holders), so rebinding costs nothing — though a rebuild triggered by
 * an Activity being destroyed terminates the engine first (see below), so a
 * genuine re-initiate follows rather than a bare reattach.
 * When the bound Activity is destroyed the client terminates the engine via
 * [HyperServiceHolder.terminate] and drops the holder — both so this
 * process-lifetime singleton doesn't pin the destroyed Activity forever
 * and so the static engine's `isInitialised` resets:
 * a bare `resetActivity()` leaves it `true`, so the fresh holder for the next
 * Activity would skip its real initiate() and never bind (breaks pay() after
 * a rotation that recreates the host Activity). That re-initiate is
 * self-triggered — an [ActivityListener] registered with [HostApp.addActivityListener]
 * in [init] replays [cachedInitPayload] whenever an Activity of
 * class [lastBoundActivityClass] resumes, so the host never needs its own
 * `onResume()` hook for this. Scoped to onResume of that one class only — not
 * onCreate/onStart, and not any other Activity — so unrelated screens (a
 * camera picker, another SDK's own Activity, ...) never trigger it, and a
 * single recreation only fires it once (iOS has no equivalent: its
 * `HyperServices` instance is never torn down, so nothing there ever goes
 * stale the same way). The host's Activity must be a [FragmentActivity]
 * (HyperServiceHolder's own requirement); if the currently tracked Activity
 * isn't one — or none is tracked yet — [process] fails gracefully via
 * [JuspayResultListener] rather than crashing.
 *
 * Back press: HyperSDK only listens on the Activity's back dispatcher, and a
 * host can take the press before it gets there. So while a payment is in
 * flight the client offers every back press to HyperSDK first, on both routes
 * a press can arrive by, and lets the host have it only when HyperSDK declines:
 * - As a BACK key event (predictive back off, or below Android 13). The
 *   Activity's `onBackPressed()` runs before the dispatcher, and React Native
 *   overrides it to ask the JS `BackHandler` first. [BackKeyInterceptor] sits
 *   on the window, ahead of the Activity.
 * - Straight to the dispatcher (predictive back on). It goes to the most
 *   recently added callback, and a host's lifecycle-bound ones are re-added
 *   above HyperSDK's whenever the Activity restarts, e.g. on return from a
 *   UPI app. [backCallback] is re-added on every resume to stay on top.
 */
internal class AndroidJuspayClient : JuspayClient {

    private companion object {
        const val TAG = "AndroidJuspayClient"
    }

    @Volatile private var holder: HyperServiceHolder? = null
    @Volatile private var boundActivity: WeakReference<FragmentActivity>? = null
    @Volatile private var lastBoundActivityClass: Class<*>? = null
    @Volatile private var cachedInitPayload: JsonObject? = null
    @Volatile private var pendingProcess: JsonObject? = null
    @Volatile private var isInitiating = false
    @Volatile override var initiateFailed = false
        private set
    private var listener: JuspayResultListener? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    /** True between HyperSDK's process() and its PROCESS_RESULT. Main thread only. */
    private var processStarted = false

    /** True between HIDE_LOADER of a started process and its PROCESS_RESULT. Main thread only. */
    private var paymentUiShown = false

    @Volatile private var interceptedActivity: WeakReference<Activity>? = null

    /** True when HyperSDK took the press; false means it is the host's to handle. */
    private fun offerBackPressToHyperSdk(): Boolean {
        val consumed = holder?.onBackPressed() == true
        Log.d { "[$TAG] back press during payment, consumedByHyperSdk=$consumed" }
        return consumed
    }

    /** Enabled only while [paymentUiShown]. Main thread only. */
    private val backCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            if (offerBackPressToHyperSdk()) return
            // Not HyperSDK's to handle: step aside for this one press so the
            // host's own callbacks (or the default back) get it.
            isEnabled = false
            try {
                boundActivity?.get()?.onBackPressedDispatcher?.onBackPressed()
            } finally {
                isEnabled = paymentUiShown
            }
        }
    }

    init {
        HostApp.addActivityListener(object : ActivityListener {
            override fun onResumed(activity: Activity) {
                if (boundActivity?.get() === activity) {
                    cachedInitPayload?.let {
                        Log.d { "[$TAG] self-heal: replaying cached init payload on resume of ${activity::class.simpleName}" }
                        doInitiate(it)
                    }
                    if (paymentUiShown) raiseBackCallback()
                }
            }

            override fun onDestroyed(activity: Activity) {
                val paymentAbandoned = synchronized(this@AndroidJuspayClient) {
                    if (boundActivity?.get() !== activity) return
                    Log.d { "[$TAG] bound activity ${activity::class.simpleName} destroyed, terminating engine and resetting state" }
                    // Read before the reset below: a started or queued process() is a payment
                    // whose PROCESS_RESULT the terminated engine will now never send.
                    val inFlight = processStarted || pendingProcess != null
                    releaseBackCallback()
                    holder?.terminate()
                    holder = null
                    boundActivity = null
                    isInitiating = false
                    mainHandler.removeCallbacks(initiateTimeout)
                    pendingProcess = null
                    inFlight
                }
                if (paymentAbandoned) {
                    Log.w { "[$TAG] bound activity destroyed mid-payment, reporting no result is coming" }
                    Log.unexpected(
                        "juspay_torn_down_mid_payment",
                        keys = mapOf("gateway" to "juspay", "operation" to "onDestroyed"),
                    ) { "[$TAG] bound activity destroyed while a payment was in flight" }
                    listener?.onTornDown()
                }
            }
        })
    }

    override val isInitialised: Boolean get() = holder?.isInitialised == true

    /** Posted by [doInitiate], removed by INITIATE_RESULT: runs only when HyperSDK stays silent. */
    private val initiateTimeout = Runnable {
        if (!isInitiating) return@Runnable
        val h = holder
        Log.w { "[$TAG] no INITIATE_RESULT after $INITIATE_TIMEOUT, holderInitialised=${h?.isInitialised}" }
        Log.unexpected(
            "initiate_timed_out",
            keys = mapOf("gateway" to "juspay", "operation" to "doInitiate", "error_code" to "initiate_timed_out"),
        ) { "[$TAG] HyperSDK sent no INITIATE_RESULT within $INITIATE_TIMEOUT" }
        onInitiateEnded(h, timedOut = true)
    }

    /**
     * The one end of an initiate, by INITIATE_RESULT or by [initiateTimeout]: records whether
     * HyperSDK is usable, and starts or fails the payment queued behind it. A timeout is a
     * failure whatever the engine's own flag says by then: that flag can turn true before the
     * result it belongs to, and the wait is what a host was promised. Main thread only.
     */
    private fun onInitiateEnded(h: HyperServiceHolder?, timedOut: Boolean = false) {
        mainHandler.removeCallbacks(initiateTimeout)
        isInitiating = false
        val initialised = !timedOut && h?.isInitialised == true
        initiateFailed = !initialised
        val pending = pendingProcess
        pendingProcess = null
        if (!initialised) terminateFailedEngine()
        if (pending == null) {
            // The timeout has reported itself; a failed INITIATE_RESULT with no payment waiting
            // would otherwise leave no trace but a debug line.
            if (!initialised && !timedOut) {
                Log.w { "[$TAG] initiate failed, no process payload queued" }
                Log.unexpected(
                    "initiate_failed",
                    keys = mapOf("gateway" to "juspay", "operation" to "onInitiateEnded", "error_code" to "initiate_failed"),
                ) { "[$TAG] initiate failed, no process payload queued" }
            }
            return
        }
        if (h != null && initialised) {
            startProcess(h, pending)
        } else {
            Log.w { "[$TAG] initiate failed while a process payload was queued" }
            Log.unexpected(
                "initiate_failed",
                keys = mapOf("gateway" to "juspay", "operation" to "onInitiateEnded", "error_code" to "initiate_failed"),
            ) { "[$TAG] initiate failed while a process payload was queued" }
            listener?.onResult(errorData("initiate_failed"))
        }
    }

    private val callback = object : HyperPaymentsCallbackAdapter() {
        override fun onEvent(json: JSONObject, responseHandler: JuspayResponseHandler?) {
            // HyperSDK normally calls back on the UI thread, but keep the
            // client state machine thread-confined even if a vendor callback
            // arrives from a worker thread.
            if (Looper.myLooper() != Looper.getMainLooper()) {
                mainHandler.post { handleEventOnMain(json) }
                return
            }
            handleEventOnMain(json)
        }

        private fun handleEventOnMain(json: JSONObject) {
            when (val event = json.optString("event")) {
                JuspayEvents.INITIATE_RESULT -> {
                    // With no FragmentActivity on screen right now there is no current holder, but
                    // the one that initiated still says whether the engine came up.
                    val h = getHolder() ?: holder
                    Log.d { "[$TAG] INITIATE_RESULT, holderInitialised=${h?.isInitialised}, hasPending=${pendingProcess != null}" }
                    onInitiateEnded(h)
                }

                JuspayEvents.PROCESS_RESULT -> {
                    val payload = json.optJSONObject("payload")
                    val status = payload?.optString("status").orEmpty()
                    val errorCode = json.optString("errorCode").ifEmpty { null }
                    Log.d { "[$TAG] PROCESS_RESULT, status=$status, errorCode=$errorCode" }
                    releaseBackCallback()
                    val result = runCatching { json.toKotlinJsonObject() }
                        .getOrElse { errorData("invalid_process_result") }
                    listener?.onResult(result)
                }

                JuspayEvents.HIDE_LOADER -> {
                    Log.d { "[$TAG] HIDE_LOADER" }
                    if (processStarted) claimBackPresses()
                    listener?.onUiPresented()
                }

                else -> {
                    Log.d { "[$TAG] unhandled event=$event" }
                }
            }
        }
    }

    /**
     * Ends the engine a failed initiate leaves behind. HyperSDK takes one initiate per instance
     * until it is terminated, and answers another with its error `JP_017`, so without this no
     * retry could work. [boundActivity] stays: the next [getHolder] for that Activity builds a
     * fresh holder, and the replay on its resume still finds it.
     */
    private fun terminateFailedEngine() = synchronized(this) {
        Log.d { "[$TAG] terminating the engine after a failed initiate" }
        holder?.terminate()
        holder = null
    }

    /**
     * Returns the holder bound to the CURRENT Activity: reuses the cached
     * one only while it's still bound to the Activity the user is looking
     * at, otherwise builds and binds a fresh one. Rebinding is what keeps a
     * payment working after rotation or navigation — a holder bound to a
     * backgrounded/destroyed Activity would render HyperSDK's UI where the
     * user can't see it. Rebinds are free: holders are thin wrappers over a
     * static HyperServices engine created once, so isInitialised survives.
     * Null when no [FragmentActivity] is available (callers report a
     * graceful error instead). All holder/boundActivity access stays under
     * the same lock the destroy listener uses — no unlocked fast path.
     * Records [activity]'s class into [lastBoundActivityClass] unconditionally (even on a plain
     * cache hit) — whichever Activity is current when a Juspay op actually runs is, by this
     * class's own design, "the Juspay Activity" for self-heal purposes.
     */
    private fun getHolder(): HyperServiceHolder? {
        val activity = HostApp.currentActivity as? FragmentActivity ?: return null
        lastBoundActivityClass = activity::class.java
        return synchronized(this) {
            holder?.takeIf { boundActivity?.get() === activity }
                ?: HyperServiceHolder(activity).also {
                    Log.d { "[$TAG] binding fresh holder to ${activity::class.simpleName}" }
                    it.setCallback(callback)
                    holder = it
                    boundActivity = WeakReference(activity)
                }
        }
    }

    override fun initiate(initPayload: JsonObject) {
        cachedInitPayload = initPayload
        HostApp.whenActivityVisible { doInitiate(initPayload) }
    }

    private fun doInitiate(initPayload: JsonObject) {
        val h = getHolder() ?: run {
            Log.w { "[$TAG] doInitiate() skipped: no FragmentActivity available" }
            Log.unexpected(
                "juspay_activity_unavailable",
                keys = mapOf("gateway" to "juspay", "operation" to "doInitiate"),
            ) { "[$TAG] doInitiate() skipped: no FragmentActivity available" }
            return
        }
        if (h.isInitialised) {
            // A usable engine is what readiness is about, whatever an earlier initiate recorded.
            initiateFailed = false
            return
        }
        if (isInitiating) return
        isInitiating = true
        mainHandler.removeCallbacks(initiateTimeout)
        mainHandler.postDelayed(initiateTimeout, INITIATE_TIMEOUT.inWholeMilliseconds)
        Log.d { "[$TAG] initiating HyperSDK" }
        h.initiate(initPayload.toOrgJson())
    }

    override fun process(processPayload: JsonObject) {
        val h = getHolder()
        if (h == null) {
            Log.w { "[$TAG] process() failed: no FragmentActivity available" }
            Log.unexpected(
                "juspay_activity_unavailable",
                keys = mapOf("gateway" to "juspay", "operation" to "process", "error_code" to "juspay_activity_unavailable"),
            ) { "[$TAG] process() failed: no FragmentActivity available" }
            listener?.onResult(errorData("juspay_activity_unavailable"))
            return
        }
        if (isInitiating) {
            // h.isInitialised can flip true before its own INITIATE_RESULT
            // actually arrives (seen after an activity rebuild post-rotation:
            // isInitialised == true ~2s after calling initiate(), but
            // INITIATE_RESULT itself didn't fire for another ~5s) — so while
            // an initiate is in flight, always queue and let INITIATE_RESULT
            // flush it, regardless of what isInitialised claims meanwhile.
            Log.d { "[$TAG] process() queued: initiate already in flight" }
            pendingProcess = processPayload
            return
        }
        if (h.isInitialised) {
            startProcess(h, processPayload)
            return
        }
        pendingProcess = processPayload
        val init = cachedInitPayload
        if (init == null) {
            pendingProcess = null
            Log.w { "[$TAG] process() failed: no cached init payload" }
            Log.unexpected(
                "juspay_not_initiated",
                keys = mapOf("gateway" to "juspay", "operation" to "process", "error_code" to "juspay_not_initiated"),
            ) { "[$TAG] process() failed: no cached init payload" }
            listener?.onResult(errorData("juspay_not_initiated"))
            return
        }
        Log.d { "[$TAG] process() triggering cold-start initiate" }
        doInitiate(init)
    }

    private fun startProcess(h: HyperServiceHolder, processPayload: JsonObject) {
        h.process(processPayload.toOrgJson())
        runOnMain { processStarted = true }
    }

    /** Starts offering back presses to HyperSDK first; undone by [releaseBackCallback]. */
    private fun claimBackPresses() {
        paymentUiShown = true
        backCallback.isEnabled = true
        raiseBackCallback()
        interceptBackKey()
    }

    /**
     * Wraps the bound Activity's window callback once. The wrapper is left in
     * place for the Activity's lifetime and passes everything through unless a
     * payment's UI is up; unwrapping could drop a callback another library
     * has since wrapped around it.
     */
    private fun interceptBackKey() {
        val activity = boundActivity?.get() ?: return
        if (interceptedActivity?.get() === activity) return
        val current = activity.window.callback ?: return
        activity.window.callback = BackKeyInterceptor(current)
        interceptedActivity = WeakReference(activity)
    }

    private inner class BackKeyInterceptor(private val delegate: Window.Callback) : Window.Callback by delegate {
        /** Set when HyperSDK took a BACK key-down, so the matching key-up is dropped too. */
        private var consumedBackDown = false

        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                when (event.action) {
                    KeyEvent.ACTION_DOWN -> {
                        if (event.repeatCount == 0) {
                            consumedBackDown = paymentUiShown && offerBackPressToHyperSdk()
                        }
                        if (consumedBackDown) return true
                    }
                    KeyEvent.ACTION_UP -> if (consumedBackDown) {
                        consumedBackDown = false
                        return true
                    }
                }
            }
            return delegate.dispatchKeyEvent(event)
        }

        // Java default methods, which `by delegate` does not forward.
        override fun onProvideKeyboardShortcuts(data: MutableList<KeyboardShortcutGroup>?, menu: Menu?, deviceId: Int) =
            delegate.onProvideKeyboardShortcuts(data, menu, deviceId)

        @RequiresApi(26)
        override fun onPointerCaptureChanged(hasCapture: Boolean) = delegate.onPointerCaptureChanged(hasCapture)
    }

    /** Moves [backCallback] to the top of the bound Activity's back dispatcher. */
    private fun raiseBackCallback() {
        val activity = boundActivity?.get() ?: return
        backCallback.remove()
        activity.onBackPressedDispatcher.addCallback(backCallback)
    }

    private fun releaseBackCallback() = runOnMain {
        processStarted = false
        paymentUiShown = false
        backCallback.isEnabled = false
        backCallback.remove()
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else mainHandler.post(block)
    }

    override fun setResultListener(listener: JuspayResultListener?) {
        this.listener = listener
    }

    override fun clearResultListener(listener: JuspayResultListener) {
        if (this.listener === listener) this.listener = null
    }

    private fun errorData(code: String): JsonObject = buildJsonObject {
        put("status", code)
        put("errorCode", code)
    }

    private fun JSONObject.toKotlinJsonObject(): JsonObject =
        lenientJson.parseToJsonElement(toString()).jsonObject
}
