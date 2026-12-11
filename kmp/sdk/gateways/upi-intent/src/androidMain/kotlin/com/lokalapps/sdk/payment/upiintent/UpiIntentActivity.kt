package com.lokalapps.sdk.payment.upiintent

import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.core.view.WindowCompat
import com.lokalapps.sdk.payment.LokalPaymentSdk
import com.lokalapps.sdk.payment.infrastructure.OperationProxy
import com.lokalapps.sdk.core.logging.Log

/**
 * Internal transparent proxy Activity that owns the UPI launch and its
 * `onActivityResult`, so the host forwards nothing. It presents the SDK's own
 * bottom-sheet chooser ([showUpiAppPicker]) and launches the picked app
 * **directly** (`Intent.setPackage`) instead of letting Android show its
 * `ResolverActivity` ("Open with…") — that system chooser draws a
 * black status bar and a slide animation and can't be restyled.
 *
 * The chooser is a floating [Dialog], so it anchors to the bottom, dims behind,
 * and handles back / tap-outside itself → [UpiIntentResultListener.onCancelled].
 *
 * Result policy (a deliberate product decision): once control has been handed
 * to a UPI app the on-device outcome is unverifiable, so **any** return maps to
 * [com.lokalapps.sdk.payment.model.PaymentResult.Pending] with the app's
 * unverified status as a hint; the host resolves the real result via its
 * backend. A [com.lokalapps.sdk.payment.model.PaymentResult.Failure] is
 * emitted only when no UPI app could be launched at all.
 */
internal class UpiIntentActivity : ComponentActivity() {

    private var dialog: Dialog? = null

    /**
     * Owns when this launch is settled, including what the platform cannot report: the system
     * destroying this proxy while the launch is still live — which on this gateway is the *expected*
     * shape of the flow, since paying means leaving for a UPI app and coming back.
     *
     * Reports Pending regardless of which side of the handoff we reached, so every unexpected UI
     * destruction follows the host's backend-reconciliation path. The handoff state is retained for
     * diagnostics because only the post-handoff case may already be moving money. Runs at most once,
     * so dismissing the picker here cannot re-enter [deliver] as a user cancellation.
     */
    private val proxy = OperationProxy(
        activity = this,
        operation = upiIntentOperation,
        tag = TAG,
        // The one field that makes an interrupted launch triageable: after the handoff the outcome is
        // unknown and a debit may already have happened, before it no payment existed at all.
        diagnostics = { mapOf(EXTRA_HANDED_OFF to handedOff.toString()) },
    ) { listener ->
        dismissPicker()
        Log.w { "[$TAG] settling interrupted UPI intent, handedOff=$handedOff" }
        listener.onUiDestroyed(handedOff, launchedPackage)
    }

    /**
     * Whether control already went to a UPI app. Saved into instance state so recovery diagnostics
     * can distinguish an interruption that may already be moving money from one that happened before
     * launch. Both cases settle as Pending; a recreation without saved state is recorded as "before".
     */
    private var handedOff: Boolean = false

    /**
     * The package the launch targeted, reported with the Pending result so the backend can tell
     * which UPI app a payment went to. Null before the handoff, and after it when the launch named
     * no package and the OS chose. Saved alongside [handedOff] for the same recreation case.
     */
    private var launchedPackage: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        makeInvisible()

        handedOff = savedInstanceState?.getBoolean(KEY_HANDED_OFF) == true
        launchedPackage = savedInstanceState?.getString(KEY_LAUNCHED_PACKAGE)

        val launch = proxy.takeLaunchOrSettle() ?: return

        val url = launch.intentUrl
        // An app-specific scheme (phonepe://…) already names its target — launch
        // directly, no chooser.
        if (!url.isGenericUpiScheme()) {
            launchApp(url, targetPackage = null)
            return
        }
        // Installed UPI apps are discovered by upi://pay, but this link may be another UPI action
        // (upi://mandate for AutoPay) that not every one of them handles. Offer only the apps that
        // can take this exact link, so a pick never dead-ends as "no UPI app installed".
        val launchable = packagesHandling(url)
        val installed = LokalPaymentSdk.installedUpiApps().filter { it.packageName in launchable }
        val allowed = launch.allowedApps
        val apps = installed.toChooserApps(allowed)
        val pinned = apps.pinnedBy(allowed)
        when {
            // Backend restricted the chooser but none of those apps are installed:
            // a deliberate dead end, so fail rather than fall back to all apps.
            allowed.isNotEmpty() && apps.isEmpty() ->
                deliver { onFailure(NO_UPI_APP, "no_allowed_upi_app_installed") }
            // No allow-list and nothing detected — best-effort plain launch (a
            // single handler opens; otherwise the OS decides).
            apps.isEmpty() ->
                launchApp(url, targetPackage = null)
            // Backend pinned one app: open it directly, no chooser.
            pinned != null ->
                launchApp(url, pinned.app.packageName)
            else ->
                dialog = showUpiAppPicker(
                    activity = this,
                    apps = apps,
                    onPick = { chooserApp -> launchApp(url, chooserApp.app.packageName) },
                    onCancel = { deliver { onCancelled() } },
                )
        }
    }

    /** Launches the UPI app for [url], targeting [targetPackage] when known so the OS never disambiguates. */
    private fun launchApp(url: String, targetPackage: String?) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            if (targetPackage != null) intent.setPackage(targetPackage)
            startActivityForResult(intent, REQ_UPI)
            // From here on the outcome is the UPI app's, so an interruption is Pending, not a
            // payment that never happened.
            handedOff = true
            launchedPackage = targetPackage
        } catch (e: ActivityNotFoundException) {
            deliver { onFailure(NO_UPI_APP, "no_upi_app_installed") }
        } catch (t: Throwable) {
            deliver { onFailure(LAUNCH_FAILED, t.message ?: "upi_intent_launch_failed") }
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_UPI) return
        // Handed off → always Pending, whatever the resultCode. The "response"
        // extra (when present) is a soft hint only; absent on many apps.
        val response = data?.getStringExtra(EXTRA_RESPONSE)
        deliver { onPending(parseClientStatus(response), launchedPackage) }
    }

    /** The packages with an Activity that handles [url], as the OS resolves it. */
    private fun packagesHandling(url: String): Set<String> {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            packageManager.queryIntentActivities(intent, 0)
        }
        return resolved.mapNotNullTo(mutableSetOf()) { it.activityInfo?.packageName }
    }

    /**
     * Makes the proxy window invisible behind the dialog: transparent system
     * bars drawn edge-to-edge, so the host's own status bar shows through
     * instead of a black/tinted strip. Done in code (not just the theme)
     * because Android 15+ ignores `statusBarColor` and only honors edge-to-edge.
     */
    private fun makeInvisible() {
        // Draw edge-to-edge so content sits behind the system bars. WindowCompat
        // handles the version split (WindowInsetsController on R+, legacy flags below).
        WindowCompat.setDecorFitsSystemWindows(window, false)
        // statusBarColor/navigationBarColor have no non-deprecated replacement: they're
        // ignored on Android 15+ (which is transparent edge-to-edge anyway), but still
        // needed to force transparent bars below API 35.
        @Suppress("DEPRECATION")
        run {
            window.statusBarColor = Color.TRANSPARENT
            window.navigationBarColor = Color.TRANSPARENT
        }
    }


    /**
     * Delivers to the parked listener at most once, clears the slot, and
     * finishes. Dismissing the picker first is what keeps that dismissal from
     * re-entering [deliver] as a cancellation.
     */
    private fun deliver(action: UpiIntentResultListener.() -> Unit) {
        dismissPicker()
        proxy.deliverTerminal { listener -> listener.action() }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_HANDED_OFF, handedOff)
        outState.putString(KEY_LAUNCHED_PACKAGE, launchedPackage)
    }

    /** Detaches the cancel listener first so dismissing here never re-enters [deliver]. */
    private fun dismissPicker() {
        dialog?.setOnCancelListener(null)
        dialog?.dismiss()
        dialog = null
    }

    private companion object {
        const val TAG = "UpiIntent"
        const val KEY_HANDED_OFF = "lokal_upi_handed_off"
        const val KEY_LAUNCHED_PACKAGE = "lokal_upi_launched_package"
        const val EXTRA_HANDED_OFF = "handed_off"
        const val REQ_UPI = 4001
        const val EXTRA_RESPONSE = "response"
        const val NO_UPI_APP = "no_upi_app"
        const val LAUNCH_FAILED = "launch_failed"
    }
}
