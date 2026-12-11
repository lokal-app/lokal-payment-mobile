package com.lokalapps.sdk.payment.infrastructure

import android.app.ActivityManager
import android.content.Context
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.lokalapps.sdk.core.logging.Log
import com.lokalapps.sdk.payment.PaymentModuleApi

/**
 * The lifecycle half of driving a [SinglePendingOperation] from a proxy Activity: *when* a started
 * operation has to be settled without a vendor result, and the guarantee it is finished cleanly either
 * way. One instance per proxy Activity instance, held as a field.
 *
 * These rules live here rather than in each gateway because they are the subtle part, and a copy that
 * drifts fails silently in opposite directions: drop the [ComponentActivity.isChangingConfigurations]
 * guard and ordinary recreations start killing live payments; narrow the destroyed-mid-operation case
 * and a destroyed payment UI wedges the host out of paying at all.
 *
 * Destruction is observed rather than reported: this class registers a [DefaultLifecycleObserver] on
 * [activity]'s own lifecycle, so a gateway needs no `onDestroy` override and cannot forget one. That
 * requires a [androidx.lifecycle.LifecycleOwner], which is why every proxy Activity extends
 * [ComponentActivity]. Deliberately *not* an Application-level
 * `HostApp.addActivityListener`: that fires for every Activity in the process, so telling
 * ours apart needs instance identity, which would mean parking a strong reference to a live Activity in
 * process-lived state — and matching by class instead would be wrong exactly when it matters, since a
 * recreation has two instances of the same class, one dying while the other legitimately drives the
 * payment. A per-instance observer needs neither.
 *
 * A gateway supplies only what is gateway-specific: [settleWithNoResult], which reports "no result is
 * coming" to whoever is waiting — its own listener's callback, and its own decision about what an
 * unknown outcome means for that flow. The current proxy gateways settle UI destruction as Pending
 * so the host follows its backend-reconciliation path, even when no provider payload is available.
 * It runs at most once per operation, inside
 * [SinglePendingOperation.Entry.deliverTerminalOnce], so it is also a safe place to tear down
 * gateway-owned UI.
 *
 * [diagnostics] optionally labels the non-fatal that accompanies a settle, for state only the gateway
 * knows and only it can judge the significance of — UPI Intent reports whether a UPI app already had
 * control, which is the difference between "the outcome is unknown and money may have moved" and
 * "nothing ever started". Read at report time rather than taken as a fixed map, since such state
 * changes while the payment runs. Values are sent through the host's configured logger, so gateways
 * should follow the host application's telemetry policy and keep the total number of keys within its
 * reporting backend's limits.
 */
@PaymentModuleApi
class OperationProxy<D : Any, L : Any>(
    private val activity: ComponentActivity,
    private val operation: SinglePendingOperation<D, L>,
    private val tag: String,
    private val diagnostics: () -> Map<String, String> = { emptyMap() },
    private val settleWithNoResult: (L) -> Unit,
) {

    private val createdAtElapsedMs = SystemClock.elapsedRealtime()
    private var started: SinglePendingOperation.Entry<D, L>? = null
    private var lastLifecycleEvent = "initialized"
    private var lifecycleEventBeforeDestroy = "none"
    private var resumeCount = 0
    private var pauseCount = 0
    private var stopCount = 0

    init {
        activity.lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onCreate(owner: LifecycleOwner) {
                    lastLifecycleEvent = "created"
                }

                override fun onStart(owner: LifecycleOwner) {
                    lastLifecycleEvent = "started"
                }

                override fun onResume(owner: LifecycleOwner) {
                    resumeCount++
                    lastLifecycleEvent = "resumed"
                }

                override fun onPause(owner: LifecycleOwner) {
                    pauseCount++
                    lastLifecycleEvent = "paused"
                }

                override fun onStop(owner: LifecycleOwner) {
                    stopCount++
                    lastLifecycleEvent = "stopped"
                }

                override fun onDestroy(owner: LifecycleOwner) {
                    lifecycleEventBeforeDestroy = lastLifecycleEvent
                    lastLifecycleEvent = "destroyed"
                    settleIfDestroyedUnsettled()
                }
            },
        )
    }

    /**
     * The launch data this Activity should drive, or `null` when there is nothing to start — a live
     * operation whose data a predecessor instance already took (a recreation, which is settled here
     * because no vendor result can reach a new instance), or no operation at all (the process died with
     * it, taking the listener too, so there is nobody to tell). Either way the Activity is finished
     * before this returns, so a caller that gets `null` needs only to return.
     *
     * Call as the first thing in `onCreate` after `super`, and never re-launch the vendor flow on a
     * `null` — re-running it on the predecessor's order risks charging twice.
     */
    fun takeLaunchOrSettle(): D? {
        val live = operation.live()
        val launch = live?.takeData()
        if (launch == null) {
            live?.let { settle(it, HANDOFF_MISSING, "recreated with no launch data") }
            activity.finish()
            return null
        }
        started = live
        return launch
    }

    /**
     * Reports a real vendor result — success, failure, the vendor's own cancellation — exactly once,
     * and finishes. Returns whether this call is the one that delivered it: `false` means the operation
     * was already settled, typically by a recovery that ran while this result was in flight.
     */
    fun deliverTerminal(deliver: (L) -> Unit): Boolean {
        val entry = started ?: return false
        started = null
        val delivered = entry.deliverTerminalOnce(deliver)
        activity.finish()
        return delivered
    }

    /**
     * Settles the operation when the Activity was destroyed while it was still live. Runs off the
     * lifecycle observer registered in [init], so no gateway has to remember it.
     *
     * The only thing that decides whether there is anything to do is whether the operation is still
     * unsettled: [SinglePendingOperation.Entry.deliverTerminalOnce] releases the slot as it delivers, so
     * every path that already reported something — [deliverTerminal], and [takeLaunchOrSettle]'s own
     * settle — leaves nothing live to find here, and the once-only gate makes this harmless even if a
     * vendor callback is racing it.
     *
     * [ComponentActivity.isFinishing] deliberately does *not* gate this. It looks like a proxy for
     * "something was already reported", but that only holds when the Activity finishes *itself* after
     * settling: anything that finishes it from outside — a task reset from relaunching via the launcher
     * icon ([android.content.Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED] clears the stack above the task
     * root), the task being swiped away, `finishAffinity`, a host-called `finish()` — finishes an
     * Activity whose payment nobody has settled, which is precisely the case this recovery exists for.
     * Gating on it would silently wedge the host out of paying until the process is restarted.
     *
     * Falls back to the installed operation when this instance never held one, so a proxy that was
     * recreated and finished immediately still cannot leave a payment unsettled.
     */
    private fun settleIfDestroyedUnsettled() {
        if (activity.isChangingConfigurations) return
        val entry = started ?: operation.live() ?: return
        settle(entry, UI_DESTROYED, "destroyed mid-operation")
    }

    private fun settle(entry: SinglePendingOperation.Entry<D, L>, code: String, trigger: String) {
        started = null
        if (!entry.deliverTerminalOnce(settleWithNoResult)) return
        Log.w { "[$tag] payment UI $trigger, reporting no result is coming" }
        // Reported as a non-fatal because a payment whose outcome nobody can determine is worth
        // counting in production - not because this is a defect: the trigger is our payment UI going
        // away, whether the system reclaimed it or something outside it finished the Activity. Without
        // it the only evidence is a logcat line nobody is watching.
        //
        // Gateway-specific evidence is evaluated only for this exceptional recovery path and is sent
        // through the host logger alongside the shared Activity/process/task state below.
        Log.unexpected(
            code,
            keys = mapOf(GATEWAY to tag, CODE to code) +
                activityDiagnostics() +
                gatewayDiagnostics(),
        ) { "[$tag] settled a payment with no gateway result: payment UI destroyed before any gateway result ($trigger)" }
    }

    /**
     * Best-effort evidence captured at the instant the proxy is destroyed. Android exposes no
     * authoritative destruction-reason API, so the combination of finishing/task/lifecycle/memory
     * state is what distinguishes a task clear from system reclamation. Diagnostics must never be
     * able to interfere with settling the payment.
     */
    private fun activityDiagnostics(): Map<String, String> = buildMap {
        put("activity_lifetime_ms", (SystemClock.elapsedRealtime() - createdAtElapsedMs).toString())
        put("activity_event_before_destroy", lifecycleEventBeforeDestroy)
        put("activity_resume_count", resumeCount.toString())
        put("activity_pause_count", pauseCount.toString())
        put("activity_stop_count", stopCount.toString())
        put("activity_is_finishing", activity.isFinishing.toString())
        put("activity_is_task_root", runCatching { activity.isTaskRoot }.getOrNull().asDiagnostic())
        put("activity_task_id", activity.taskId.toString())
        put(
            "activity_launch_intent",
            runCatching { activity.intent?.toUri(android.content.Intent.URI_INTENT_SCHEME) }
                .getOrNull()
                .asDiagnostic(),
        )

        runCatching {
            val activityManager =
                activity.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val process = activityManager.runningAppProcesses
                ?.firstOrNull { it.pid == android.os.Process.myPid() }
            put("process_importance", process?.importance.asDiagnostic())

            val memory = ActivityManager.MemoryInfo()
            activityManager.getMemoryInfo(memory)
            put("system_available_memory_mb", memory.availMem.toMegabytes().toString())
            put("system_is_low_memory", memory.lowMemory.toString())

            val task = activityManager.appTasks
                .firstOrNull { it.taskInfo.taskId == activity.taskId }
                ?.taskInfo
            put("task_top_activity", task?.topActivity?.flattenToShortString().asDiagnostic())
            put("task_base_activity", task?.baseActivity?.flattenToShortString().asDiagnostic())
            put(
                "task_base_intent",
                task?.baseIntent?.toUri(android.content.Intent.URI_INTENT_SCHEME).asDiagnostic(),
            )
            put("task_num_activities", task?.numActivities.asDiagnostic())
        }.onFailure { error ->
            put("activity_diagnostics_error", error.javaClass.name)
        }

        val runtime = Runtime.getRuntime()
        put("jvm_heap_used_mb", (runtime.totalMemory() - runtime.freeMemory()).toMegabytes().toString())
        put("jvm_heap_max_mb", runtime.maxMemory().toMegabytes().toString())
    }

    private fun gatewayDiagnostics(): Map<String, String> =
        runCatching(diagnostics).getOrElse { error ->
            mapOf("gateway_diagnostics_error" to error.javaClass.name)
        }

    private companion object {
        const val GATEWAY = "gateway"
        const val CODE = "code"

        /** A proxy that was still driving a payment was destroyed, by the system or otherwise. */
        const val UI_DESTROYED = "payment_recovery_ui_destroyed"

        /** A proxy was recreated after its predecessor had already started the vendor flow. */
        const val HANDOFF_MISSING = "payment_recovery_handoff_missing"
    }
}

private fun Boolean?.asDiagnostic(): String = this?.toString() ?: "null"

private fun Int?.asDiagnostic(): String = this?.toString() ?: "null"

private fun String?.asDiagnostic(): String = this?.take(MAX_DIAGNOSTIC_VALUE_LENGTH) ?: "null"

private fun Long.toMegabytes(): Long = this / (1024L * 1024L)

private const val MAX_DIAGNOSTIC_VALUE_LENGTH = 1_024
