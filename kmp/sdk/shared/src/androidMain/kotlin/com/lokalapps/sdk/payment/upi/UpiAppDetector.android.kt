package com.lokalapps.sdk.payment.upi

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.net.Uri
import android.os.Build
import com.lokalapps.sdk.core.app.HostApp

/**
 * Android actual: discovers UPI apps dynamically by asking [PackageManager]
 * which activities can handle the standard `upi://pay` deep link. This finds
 * every installed UPI app (not just a hardcoded set), including ones released
 * after this SDK build.
 *
 * Requires the `<queries>` element for `upi://pay` in this module's manifest so
 * the packages stay visible under Android 11+ package-visibility filtering.
 */
internal actual fun detectInstalledUpiApps(): List<UpiApp> {
    val context: Context = HostApp.application ?: HostApp.currentActivity ?: return emptyList()
    val pm = context.packageManager
    // An app is listed when it takes upi://pay; whether it also takes AutoPay links is a second
    // question to the OS, answered per package.
    val mandatePackages = pm.packagesHandling(UpiAction.MANDATE).toSet()

    return pm.packagesHandling(UpiAction.PAY)
        .asSequence()
        .distinct()
        .map { packageName ->
            val label = runCatching {
                pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
            }.getOrDefault(packageName)
            UpiApp(
                displayName = label,
                packageName = packageName,
                urlScheme = null,
                supports = listOfNotNull(UpiAction.PAY, UpiAction.MANDATE.takeIf { packageName in mandatePackages }),
            )
        }
        .toList()
}

/** The packages with an Activity that handles the standard `upi://` link for [action]. */
private fun PackageManager.packagesHandling(action: UpiAction): List<String> {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("upi://${action.host}"))
    val resolved: List<ResolveInfo> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            queryIntentActivities(intent, 0)
        }
    return resolved.mapNotNull { it.activityInfo?.packageName }
}
