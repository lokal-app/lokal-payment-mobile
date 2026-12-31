package com.lokalapps.sdk.payment.juspay

import vendor.HyperSDK.HyperServices
import com.lokalapps.sdk.core.app.HostApp
import com.lokalapps.sdk.payment.json.lenientJson
import com.lokalapps.sdk.payment.json.toPlainMap
import com.lokalapps.sdk.core.logging.Log
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import platform.Foundation.NSBundle
import platform.Foundation.NSData
import platform.Foundation.NSJSONSerialization
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.dataWithContentsOfFile
import platform.UIKit.UIActivityIndicatorView
import platform.UIKit.UIActivityIndicatorViewStyleLarge
import platform.UIKit.UIColor
import platform.UIKit.UIModalPresentationOverFullScreen
import platform.UIKit.UIViewController
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.dispatch_after
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_time
import kotlin.concurrent.Volatile

@OptIn(ExperimentalForeignApi::class)
internal actual fun createJuspayClient(tenantId: String): JuspayClient = IOSJuspayClient(tenantId)

/**
 * Implemented against the HyperSDK.xcframework header (Hyper.h). Unlike
 * Android's delegate-based HyperPaymentsCallbackAdapter, HyperServices uses a
 * plain repeating callback block — mirrors AndroidJuspayClient's
 * initiate→process handshake and event mapping, adapted to that shape.
 *
 * No host-supplied UIViewController: Core's [HostApp.topViewController]
 * is looked up fresh whenever HyperSDK needs one,
 * instead of the host constructing and holding a handle. A payment draws on a
 * view controller of this client's own ([paymentContainer]), presented over the
 * screen that is on top when the payment starts and dismissed when its
 * `process_result` arrives: HyperSDK leaves taking its page down to the app,
 * and the screen that was on top at initiate may be gone by then. [initiate] never
 * shows a loader or presents anything — HyperSDK's initiate step is UI-invisible
 * (mirrors Android, where initiate() only caches the payload) — only
 * [process]'s cold-start branch (waiting on a fresh initiate before it can
 * process) shows one, since that's the only path where the user is actually
 * looking at the screen and waiting.
 *
 * No host-supplied clientId either: [resolveClientId] reads it straight out of
 * the bundled `LokalJuspayConfig.json` — NOT `MerchantConfig.json`, whose
 * `clientConfigs` shape is Juspay's contract rather than ours (see
 * [resolveClientId]). `JuspayHostContributor` generates both from the host's
 * `juspayClientId` Gradle property and declares them as bundled resources, so
 * Core's host plugin makes them app-target members — mirrors Android, which
 * resolves its clientId entirely internally too (via `hypersdk.plugin`'s
 * baked-in config), so neither platform ever takes one as a Kotlin-code
 * parameter.
 *
 * ⚠️ Event/status field names below (event, payload.status, orderId,
 * epgTxnId, errorCode, errorMessage) are assumed identical to Android's —
 * it isn't confirmed that iOS emits the same keys.
 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
internal class IOSJuspayClient(private val tenantId: String) : JuspayClient {

    private companion object {
        const val TAG = "IOSJuspayClient"
    }

    private val clientId = resolveClientId()

    /** Replaced after a failed initiate: see [replaceFailedEngine]. Main thread only. */
    private var services = HyperServices(tenantId = tenantId, clientId = clientId)

    private var initiating = false

    /**
     * Counts initiates, so a timeout only ends the initiate that armed it, and an event from an
     * engine that has since been replaced is dropped. Main thread only.
     */
    private var initiateAttempt = 0

    @Volatile override var initiateFailed = false
        private set
    private var cachedInitPayload: JsonObject? = null
    private var pendingProcess: JsonObject? = null
    private var listener: JuspayResultListener? = null
    private var loader: UIActivityIndicatorView? = null

    /**
     * What HyperSDK draws a payment on, from [startProcess] until [dismissPaymentContainer].
     * Main thread only.
     */
    private var paymentContainer: UIViewController? = null

    override val isInitialised: Boolean get() = services.isInitialised()

    override fun initiate(initPayload: JsonObject) {
        cachedInitPayload = initPayload
        startInitiate(initPayload, showLoader = false)
    }

    override fun process(processPayload: JsonObject) {
        if (services.isInitialised()) {
            startProcess(processPayload)
            return
        }
        pendingProcess = processPayload
        if (initiating) {
            Log.d { "[$TAG] process() queued: initiate already in flight" }
            return
        }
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
        startInitiate(init, showLoader = true)
    }

    /**
     * Presents [paymentContainer] over the screen that is on top now and starts the payment on
     * it. Clear and unanimated, so the app's screen stays in view until HyperSDK draws its own.
     */
    private fun startProcess(processPayload: JsonObject) {
        val payload = processPayload.toPlainMap()
        // Still up from a payment that never ended: HyperSDK draws the new one on it.
        paymentContainer?.takeIf { it.presentingViewController != null }?.let {
            services.process(it, payload)
            return
        }
        val viewController = HostApp.topViewController()
        if (viewController == null) {
            Log.w { "[$TAG] process failed: no topmost view controller available" }
            Log.unexpected(
                "juspay_no_view_controller",
                keys = mapOf("gateway" to "juspay", "operation" to "startProcess", "error_code" to "juspay_no_view_controller"),
            ) { "[$TAG] process failed: no topmost view controller available" }
            hideLoader()
            listener?.onResult(errorData("juspay_no_view_controller"))
            return
        }
        val container = UIViewController()
        container.modalPresentationStyle = UIModalPresentationOverFullScreen
        container.view.backgroundColor = UIColor.clearColor
        paymentContainer = container
        viewController.presentViewController(container, animated = false) {
            // Dismissed while it was going up: the payment was abandoned.
            if (paymentContainer === container) services.process(container, payload)
        }
    }

    /**
     * Takes HyperSDK's page down with the view controller it was drawn on, then runs [then].
     * Unanimated: a host may present its own result screen from [then]. Main thread only.
     */
    private fun dismissPaymentContainer(then: () -> Unit = {}) {
        val container = paymentContainer
        paymentContainer = null
        // Asked of the presenter: asked of the container, it would take down only what
        // HyperSDK presented over it (its bank page), and leave the container up.
        val presenter = container?.presentingViewController
        if (presenter == null) {
            then()
            return
        }
        presenter.dismissViewControllerAnimated(false) { then() }
    }

    private fun startInitiate(initPayload: JsonObject, showLoader: Boolean) {
        if (services.isInitialised()) {
            // A usable HyperSDK is what readiness is about, whatever an earlier initiate recorded.
            initiateFailed = false
            return
        }
        if (initiating) return
        val viewController = HostApp.topViewController()
        if (viewController == null) {
            Log.w { "[$TAG] initiate failed: no topmost view controller available" }
            Log.unexpected(
                "juspay_no_view_controller",
                keys = mapOf("gateway" to "juspay", "operation" to "startInitiate", "error_code" to "juspay_no_view_controller"),
            ) { "[$TAG] initiate failed: no topmost view controller available" }
            listener?.onResult(errorData("juspay_no_view_controller"))
            return
        }
        initiating = true
        val attempt = ++initiateAttempt
        dispatch_after(dispatch_time(DISPATCH_TIME_NOW, INITIATE_TIMEOUT.inWholeNanoseconds), dispatch_get_main_queue()) {
            if (initiating && attempt == initiateAttempt) onInitiateTimedOut()
        }
        Log.d { "[$TAG] initiating HyperSDK, showLoader=$showLoader" }
        if (showLoader) showLoader(viewController)
        services.initiate(viewController, initPayload.toPlainMap()) { data ->
            if (attempt == initiateAttempt) onEvent(data)
        }
    }

    private fun onInitiateTimedOut() {
        Log.w { "[$TAG] no INITIATE_RESULT after $INITIATE_TIMEOUT, initialised=${services.isInitialised()}" }
        Log.unexpected(
            "initiate_timed_out",
            keys = mapOf("gateway" to "juspay", "operation" to "startInitiate", "error_code" to "initiate_timed_out"),
        ) { "[$TAG] HyperSDK sent no INITIATE_RESULT within $INITIATE_TIMEOUT" }
        onInitiateEnded(timedOut = true)
    }

    /**
     * The one end of an initiate, by INITIATE_RESULT or by its timeout: records whether HyperSDK
     * is usable, and starts or fails the payment queued behind it. A timeout is a failure
     * whatever the engine's own flag says by then: the wait is what a host was promised. Main
     * thread only.
     */
    private fun onInitiateEnded(timedOut: Boolean = false) {
        initiating = false
        val initialised = !timedOut && services.isInitialised()
        initiateFailed = !initialised
        val pending = pendingProcess
        pendingProcess = null
        if (!initialised) replaceFailedEngine()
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
        if (initialised) {
            startProcess(pending)
        } else {
            Log.w { "[$TAG] initiate failed while a process payload was queued" }
            Log.unexpected(
                "initiate_failed",
                keys = mapOf("gateway" to "juspay", "operation" to "onInitiateEnded", "error_code" to "initiate_failed"),
            ) { "[$TAG] initiate failed while a process payload was queued" }
            // The loader a cold-start initiate put up has no hide_loader coming to remove it.
            hideLoader()
            listener?.onResult(errorData("initiate_failed"))
        }
    }

    /**
     * Ends the engine a failed initiate leaves behind and makes a new one for the retry. HyperSDK
     * takes one initiate per instance until it is terminated, and answers another with its error
     * `JP_017`. Moving [initiateAttempt] on drops whatever the old engine still sends.
     */
    private fun replaceFailedEngine() {
        Log.d { "[$TAG] replacing the engine after a failed initiate" }
        initiateAttempt++
        services.terminate()
        services = HyperServices(tenantId = tenantId, clientId = clientId)
    }

    /**
     * A plain native UIKit view (not SwiftUI — nothing here requires it, and
     * Kotlin/Native cinterop doesn't bridge SwiftUI cleanly anyway), added
     * directly onto the topmost view controller's view since HyperSDK's own
     * UI doesn't appear until it's done initiating. Juspay's own
     * `hide_loader` event is the signal to remove it.
     */
    private fun showLoader(viewController: UIViewController) {
        val view = viewController.view
        val indicator = UIActivityIndicatorView(activityIndicatorStyle = UIActivityIndicatorViewStyleLarge)
        indicator.center = view.center
        indicator.startAnimating()
        view.addSubview(indicator)
        loader = indicator
    }

    private fun hideLoader() {
        loader?.stopAnimating()
        loader?.removeFromSuperview()
        loader = null
    }

    override fun setResultListener(listener: JuspayResultListener?) {
        this.listener = listener
    }

    /**
     * Also takes down a payment's view controller that no `process_result` did, as when the
     * app stops collecting the payment: left up, clear and over the whole screen, it would
     * swallow every touch.
     */
    override fun clearResultListener(listener: JuspayResultListener) {
        if (this.listener !== listener) return
        this.listener = null
        dispatch_async(dispatch_get_main_queue()) {
            if (this.listener == null) dismissPaymentContainer()
        }
    }

    private fun onEvent(data: Map<Any?, *>?) {
        val eventData = data ?: return
        val event = eventData["event"] as? String
        when (event) {
            JuspayEvents.INITIATE_RESULT -> {
                Log.d { "[$TAG] INITIATE_RESULT, initialised=${services.isInitialised()}, hasPending=${pendingProcess != null}" }
                onInitiateEnded()
            }

            JuspayEvents.HIDE_LOADER -> {
                Log.d { "[$TAG] HIDE_LOADER" }
                hideLoader()
                listener?.onUiPresented()
            }

            JuspayEvents.PROCESS_RESULT -> {
                @Suppress("UNCHECKED_CAST")
                val payload = eventData["payload"] as? Map<Any?, *>
                val status = (payload?.get("status") as? String).orEmpty()
                val errorCode = eventData["errorCode"] as? String
                Log.d { "[$TAG] PROCESS_RESULT, status=$status, errorCode=$errorCode" }
                val result = runCatching { eventData.toKotlinJsonObject() }
                    .getOrElse { errorData("invalid_process_result") }
                // The result follows the dismissal, so a host can present from it at once.
                // To the listener of the payment that ended, and only while it is still the one
                // set: one cleared meanwhile has stopped collecting, and one set meanwhile
                // belongs to another payment.
                val target = listener
                dismissPaymentContainer { if (listener === target) target?.onResult(result) }
            }

            else -> {
                Log.d { "[$TAG] unhandled event=$event" }
            }
        }
    }

    private fun errorData(code: String): JsonObject = buildJsonObject {
        put("status", code)
        put("errorCode", code)
    }

    private fun Map<Any?, *>.toKotlinJsonObject(): JsonObject {
        val jsonData = checkNotNull(NSJSONSerialization.dataWithJSONObject(this, 0uL, null)) {
            "Juspay process_result could not be serialized as JSON."
        }
        val jsonText = NSString.create(jsonData, NSUTF8StringEncoding).toString()
        return lenientJson.parseToJsonElement(jsonText).jsonObject
    }

    /**
     * Reads the merchant clientId out of the bundled `LokalJuspayConfig.json`
     * (`{"clientId": "<client-id>"}`) — a small SDK-owned file whose schema this SDK fully
     * controls, generated by `JuspayHostContributor` from the host's `juspayClientId` Gradle
     * property, beside the app's `.xcodeproj`. Deliberately NOT HyperSDK's own
     * `MerchantConfig.json`: that file's `clientConfigs` shape is Juspay's contract, not ours,
     * so reading it here would couple runtime clientId resolution to a schema we don't own.
     * Parses via `NSJSONSerialization` rather than round-tripping through
     * `NSString`/kotlinx.serialization, matching `JsonObject.toPlainMap`'s existing
     * Foundation-native idiom.
     */
    @Suppress("UNCHECKED_CAST")
    private fun resolveClientId(): String {
        val path = NSBundle.mainBundle.pathForResource("LokalJuspayConfig", ofType = "json")
        checkNotNull(path) {
            "LokalJuspayConfig.json not found in the app bundle. Ensure it's a member of your " +
                "app target — the Lokal Payment SDK generates it beside your app's .xcodeproj " +
                "from the 'juspayClientId' Gradle property."
        }
        val data = NSData.dataWithContentsOfFile(path)
        checkNotNull(data) { "Could not read LokalJuspayConfig.json at $path." }
        val json = NSJSONSerialization.JSONObjectWithData(data, 0uL, null) as? Map<Any?, Any?>
        val clientId = json?.get("clientId") as? String
        return checkNotNull(clientId) {
            "LokalJuspayConfig.json has no 'clientId' entry — check the 'juspayClientId' " +
                "Gradle property is set on your KMP module."
        }
    }
}
