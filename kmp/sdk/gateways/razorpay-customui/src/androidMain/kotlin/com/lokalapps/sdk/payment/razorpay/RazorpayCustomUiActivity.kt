package com.lokalapps.sdk.payment.razorpay

import android.app.Dialog
import android.animation.ValueAnimator
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Canvas
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import com.lokalapps.sdk.core.app.HostApp
import com.lokalapps.sdk.payment.infrastructure.BridgeErrorCodes
import com.lokalapps.sdk.payment.infrastructure.OperationProxy
import com.lokalapps.sdk.payment.infrastructure.SinglePendingOperation
import com.lokalapps.sdk.payment.json.toOrgJson
import com.lokalapps.sdk.core.logging.Log
import com.razorpay.PaymentData
import com.razorpay.PaymentResultWithDataListener
import com.razorpay.Razorpay
import org.json.JSONObject

/**
 * The single in-flight Custom UI payment: its launch payload for [RazorpayCustomUiActivity] to pick up
 * (a listener isn't Parcelable, so none of it can ride along in the launch Intent), and the listener
 * waiting for the result until the payment is settled. See [SinglePendingOperation] for why those two
 * lifetimes are tracked separately.
 */
internal val razorpayCustomUiOperation =
    SinglePendingOperation<CustomUiLaunch, RazorpayCustomUiResultListener>()

/** What the proxy needs to submit the payment, and nothing that outlives submitting it. */
internal class CustomUiLaunch(
    val key: String,
    val data: JSONObject,
)

/**
 * Drives Razorpay's Custom UI (Razorpay.submit()) flow on Android by launching
 * [RazorpayCustomUiActivity], an internal proxy that owns the WebView
 * Razorpay requires and implements its result listener — mirrors
 * `:razorpay-checkout`'s AndroidRazorpayCheckoutClient for hosted Checkout.
 * The Activity to launch it from comes from Core's [HostApp] at call time,
 * not a host-supplied handle. Unlike
 * AndroidRazorpayCheckoutClient, this one implements no shared interface —
 * this module has no iOS counterpart or factory indirection to satisfy — so
 * it lives alongside the rest of the Android-only proxy machinery it drives.
 */
internal class AndroidRazorpayCustomUiClient {

    private var listener: RazorpayCustomUiResultListener? = null

    fun submit(config: RazorpayCustomUiConfig) {
        val activity = HostApp.currentActivity
        if (activity == null) {
            listener?.onPaymentError(ACTIVITY_UNAVAILABLE_ERROR, "razorpay_activity_unavailable")
            return
        }
        val launch = CustomUiLaunch(key = config.razorpayKey, data = config.data.toOrgJson())
        // Refused while a payment is still unsettled, not merely while one is being launched — the
        // operation slot tracks the payment.
        val entry = razorpayCustomUiOperation.tryInstall(launch, listener)
        if (entry == null) {
            listener?.onPaymentError(BRIDGE_BUSY_ERROR, BridgeErrorCodes.HANDOFF_IN_PROGRESS)
            return
        }
        try {
            activity.startActivity(Intent(activity, RazorpayCustomUiActivity::class.java))
        } catch (t: Throwable) {
            // Nothing was started, so abandon the slot rather than settling a payment that never was.
            razorpayCustomUiOperation.clearIfOwned(entry)
            listener?.onPaymentError(ACTIVITY_LAUNCH_ERROR, BridgeErrorCodes.ACTIVITY_LAUNCH_FAILED)
        }
    }

    fun setPaymentResultListener(listener: RazorpayCustomUiResultListener?) {
        this.listener = listener
    }

    private companion object {
        // Non-zero and distinct from Razorpay's own PAYMENT_CANCELLED (5) so
        // the orchestrator classifies it as a failure, not a cancel.
        const val ACTIVITY_UNAVAILABLE_ERROR = 2
        const val BRIDGE_BUSY_ERROR = 3
        const val ACTIVITY_LAUNCH_ERROR = 4
    }
}

/**
 * Internal proxy Activity that owns the WebView Razorpay's Custom UI
 * (submit()) flow requires as a JS bridge (never shown to the user) and
 * satisfies Razorpay's requirement that the Activity calling submit()
 * implement its result listener — mirrors RazorpayCheckoutActivity's role for
 * hosted Checkout. Keeping this here means the host never supplies a WebView,
 * never forwards onActivityResult, and only ever passes an Activity to launch
 * this one. Runs translucent with no UI of its own — which suits methods that
 * hand off to an external app (e.g. UPI Intent), where only that app's screen
 * appears. Methods needing in-app UI (card fields, OTP/3DS) aren't rendered.
 */
internal class RazorpayCustomUiActivity : ComponentActivity(), PaymentResultWithDataListener {

    private var razorpay: Razorpay? = null
    private var bridgeWebView: WebView? = null
    private var submittedAtElapsedMs: Long? = null
    private var submitData: JSONObject? = null
    private var savedInstanceStatePresent = false
    private var saveInstanceStateCalled = false
    private var pausedAfterSubmit = false
    private var resumedAfterSubmitPause = false
    private var backPressed = false
    private var lastActivityResultRequestCode: Int? = null
    private var lastActivityResultCode: Int? = null
    private var lastActivityResultIntent: Intent? = null
    private var activityResultAtElapsedMs: Long? = null
    private var isUpiIntentOperation = false
    private var isAwaitingGatewayCallback = false
    private var gatewayCallbackReceived = false
    private var backConsumedDuringGraceCount = 0
    private var loadingDialog: Dialog? = null
    private val callbackGraceHandler = Handler(Looper.getMainLooper())
    private val callbackGraceTimeout = Runnable(::onCallbackGracePeriodExpired)

    /**
     * Owns when this payment is settled, including the case Razorpay cannot report: the system
     * destroying this proxy mid-payment while the process lives on. This flow hands off to external UPI
     * apps, so being backgrounded and reclaimed is an ordinary thing to happen.
     */
    private val proxy = OperationProxy(
        activity = this,
        operation = razorpayCustomUiOperation,
        tag = TAG,
        diagnostics = ::recoveryDiagnostics,
        settleWithNoResult = { listener -> listener.onUiDestroyed() },
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        savedInstanceStatePresent = savedInstanceState != null
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    backPressed = true
                    if (isAwaitingGatewayCallback) {
                        backConsumedDuringGraceCount++
                        Log.d { "[$TAG] ignoring Back while awaiting Razorpay's UPI callback" }
                        return
                    }
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            },
        )

        val launch = proxy.takeLaunchOrSettle() ?: return
        submitData = launch.data
        isUpiIntentOperation = isRazorpayCustomUiUpiIntent(
            launch.data.optString(UPI_APP_PACKAGE_NAME_KEY),
        )
        showLoadingDialog()

        try {
            bridgeWebView = WebView(this)
            Razorpay(this, launch.key)
                .apply { setWebView(requireNotNull(bridgeWebView)) }
                .also { client ->
                    razorpay = client
                    submittedAtElapsedMs = SystemClock.elapsedRealtime()
                    client.submit(launch.data, this)
                }
        } catch (t: Throwable) {
            deliverError(GENERIC_ERROR, t.message)
        }
    }

    override fun onDestroy() {
        callbackGraceHandler.removeCallbacks(callbackGraceTimeout)
        loadingDialog?.dismiss()
        loadingDialog = null
        super.onDestroy()
    }

    private fun showLoadingDialog() {
        val content = FrameLayout(this).apply {
            addView(
                CircularLoadingView(this@RazorpayCustomUiActivity, resolvePrimaryColor()),
                FrameLayout.LayoutParams(
                    dp(40),
                    dp(40),
                    Gravity.CENTER,
                ),
            )
        }
        loadingDialog = Dialog(this).apply {
            setCancelable(false)
            setCanceledOnTouchOutside(false)
            setOnKeyListener { _, keyCode, event ->
                if (keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    onBackPressedDispatcher.onBackPressed()
                    true
                } else {
                    false
                }
            }
            window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setContentView(content)
            show()
            window?.setLayout(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun resolvePrimaryColor(): Int {
        val primaryAttribute = resources.getIdentifier("colorPrimary", "attr", packageName)
        if (primaryAttribute == 0) return DEFAULT_PRIMARY_COLOR

        val value = TypedValue()
        if (!theme.resolveAttribute(primaryAttribute, value, true)) return DEFAULT_PRIMARY_COLOR
        return if (value.resourceId != 0) {
            resources.getColor(value.resourceId)
        } else {
            value.data
        }
    }

    override fun onResume() {
        super.onResume()
        if (pausedAfterSubmit) resumedAfterSubmitPause = true
    }

    override fun onPause() {
        if (submittedAtElapsedMs != null) pausedAfterSubmit = true
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        saveInstanceStateCalled = true
        super.onSaveInstanceState(outState)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        lastActivityResultRequestCode = requestCode
        lastActivityResultCode = resultCode
        lastActivityResultIntent = data
        super.onActivityResult(requestCode, resultCode, data)

        // Forward every result. Razorpay currently uses request code 99 for UPI Intent, but that is
        // an implementation detail rather than a public Custom UI contract and may change later.
        val resultStatus = data?.getStringExtra(STATUS_EXTRA)
        val resultReason = data.resultReason()
        val isExplicitBackPress = isUpiIntentOperation && isRazorpayCustomUiBackPressed(
            status = resultStatus,
            reason = resultReason,
        )
        razorpay?.onActivityResult(requestCode, resultCode, data)

        // Razorpay may synchronously deliver a callback from onActivityResult. Only provide our own
        // cancellation fallback or begin the grace period if that did not already settle the payment.
        if (isExplicitBackPress) {
            if (!gatewayCallbackReceived) {
                deliverError(RazorpayCustomUiErrorCodes.PAYMENT_CANCELLED, "BACK_PRESSED")
            }
            return
        }
        startCallbackGracePeriodIfNeeded()
    }

    private fun startCallbackGracePeriodIfNeeded() {
        if (!isUpiIntentOperation || gatewayCallbackReceived || isAwaitingGatewayCallback) return

        activityResultAtElapsedMs = SystemClock.elapsedRealtime()
        isAwaitingGatewayCallback = true
        callbackGraceHandler.postDelayed(callbackGraceTimeout, CALLBACK_GRACE_PERIOD_MS)
        Log.d { "[$TAG] awaiting Razorpay callback for ${CALLBACK_GRACE_PERIOD_MS}ms after UPI result" }
    }

    private fun onCallbackGracePeriodExpired() {
        if (!isAwaitingGatewayCallback || gatewayCallbackReceived) return

        isAwaitingGatewayCallback = false
        val delivered = proxy.deliverTerminal { listener -> listener.onCallbackTimeout() }
        if (delivered) {
            Log.w { "[$TAG] no Razorpay callback after ${CALLBACK_GRACE_PERIOD_MS}ms, reporting pending" }
        }
    }

    private fun stopCallbackGracePeriod() {
        isAwaitingGatewayCallback = false
        callbackGraceHandler.removeCallbacks(callbackGraceTimeout)
    }

    private fun Intent?.resultReason(): String? =
        this?.getStringExtra(RESULT_DATA_EXTRA)
            ?.let { resultData -> runCatching { JSONObject(resultData).optString(REASON_KEY) }.getOrNull() }

    override fun onPaymentSuccess(razorpayPaymentId: String?, paymentData: PaymentData?) {
        gatewayCallbackReceived = true
        stopCallbackGracePeriod()
        proxy.deliverTerminal { listener ->
            listener.onPaymentSuccess(
                paymentId = razorpayPaymentId.orEmpty(),
                orderId = paymentData?.orderId,
                signature = paymentData?.signature.orEmpty(),
            )
        }
    }

    override fun onPaymentError(code: Int, description: String?, paymentData: PaymentData?) {
        deliverError(code, description)
    }

    private fun deliverError(code: Int, description: String?) {
        gatewayCallbackReceived = true
        stopCallbackGracePeriod()
        proxy.deliverTerminal { listener -> listener.onPaymentError(code, description) }
    }

    private fun recoveryDiagnostics(): Map<String, String> {
        val now = SystemClock.elapsedRealtime()
        val data = submitData
        val resultIntent = lastActivityResultIntent
        val recoveryHint = when {
            backPressed -> "proxy_back_pressed"
            lastActivityResultRequestCode != null -> "result_intent_without_gateway_callback"
            resumedAfterSubmitPause -> "returned_without_gateway_callback"
            isFinishing -> "activity_finished_or_task_cleared"
            savedInstanceStatePresent -> "activity_recreated_without_callback"
            saveInstanceStateCalled -> "state_saved_then_destroyed"
            else -> "system_or_external_destroy"
        }
        return buildMap {
            put("razorpay_recovery_hint", recoveryHint)
            put("razorpay_time_since_submit_ms", submittedAtElapsedMs?.let { now - it }.asDiagnostic())
            put("razorpay_activity_result_request_code", lastActivityResultRequestCode.asDiagnostic())
            put("razorpay_activity_result_code", lastActivityResultCode.asDiagnostic())
            put("razorpay_activity_result_data_present", (resultIntent != null).toString())
            put(
                "razorpay_activity_result_intent",
                resultIntent?.toUri(Intent.URI_INTENT_SCHEME).asDiagnostic(),
            )
            put(
                "razorpay_activity_result_status",
                resultIntent?.getStringExtra(STATUS_EXTRA).nonBlankDiagnostic(),
            )
            put("razorpay_activity_result_reason", resultIntent.resultReason().nonBlankDiagnostic())
            put(
                "razorpay_time_since_activity_result_ms",
                activityResultAtElapsedMs?.let { now - it }.asDiagnostic(),
            )
            put("razorpay_upi_intent_operation", isUpiIntentOperation.toString())
            put("razorpay_callback_grace_active", isAwaitingGatewayCallback.toString())
            put("razorpay_back_consumed_during_grace_count", backConsumedDuringGraceCount.toString())
            put("razorpay_order_id", data?.optString("order_id").nonBlankDiagnostic())
            put("razorpay_upi_app_package", data?.optString("upi_app_package_name").nonBlankDiagnostic())
            put("razorpay_method", data?.optString("method").nonBlankDiagnostic())
            put("razorpay_flow", data?.optString("_[flow]").nonBlankDiagnostic())
            put("razorpay_instance_present", (razorpay != null).toString())
        }
    }

    private companion object {
        const val TAG = "RazorpayCustomUi"
        const val STATUS_EXTRA = "Status"
        const val RESULT_DATA_EXTRA = "result_data"
        const val REASON_KEY = "reason"
        const val UPI_APP_PACKAGE_NAME_KEY = "upi_app_package_name"
        const val CALLBACK_GRACE_PERIOD_MS = 8_000L
        val DEFAULT_PRIMARY_COLOR = Color.rgb(63, 81, 181)

        // Non-zero so the orchestrator classifies it as a failure, not a cancel.
        const val GENERIC_ERROR = 1
    }
}

private fun Int?.asDiagnostic(): String = this?.toString() ?: "null"

private fun Long?.asDiagnostic(): String = this?.toString() ?: "null"

private fun String?.asDiagnostic(): String = this?.take(MAX_DIAGNOSTIC_VALUE_LENGTH) ?: "null"

private fun String?.nonBlankDiagnostic(): String = this?.takeIf(String::isNotBlank) ?: "null"

private const val MAX_DIAGNOSTIC_VALUE_LENGTH = 1_024

private class CircularLoadingView(
    context: android.content.Context,
    color: Int,
) : View(context) {

    private val arcBounds = android.graphics.RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 4f * resources.displayMetrics.density
    }
    private var rotationDegrees = 0f
    private val animator = ValueAnimator.ofFloat(0f, 360f).apply {
        duration = 900L
        repeatCount = ValueAnimator.INFINITE
        addUpdateListener {
            rotationDegrees = it.animatedValue as Float
            invalidate()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        animator.start()
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val inset = paint.strokeWidth / 2f
        arcBounds.set(inset, inset, width - inset, height - inset)
        canvas.drawArc(arcBounds, rotationDegrees - 45f, 270f, false, paint)
    }
}
