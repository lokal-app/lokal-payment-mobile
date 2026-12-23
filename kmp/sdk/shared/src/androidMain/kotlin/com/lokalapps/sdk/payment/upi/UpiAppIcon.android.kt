package com.lokalapps.sdk.payment.upi

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import com.lokalapps.sdk.core.app.HostApp
import java.io.ByteArrayOutputStream
import java.io.File

// The PNG's side in dp: large enough for a list row or a grid tile on any screen density.
private const val ICON_DP = 96

// Where iconFileUri() writes, under the app's cache directory.
private const val ICON_DIR = "lokal-payment/upi-icons"

private fun hostContext(): Context? = HostApp.application ?: HostApp.currentActivity

/**
 * The launcher icon of this UPI app as Android's own type, for a host that
 * draws its list with Views or needs the [Drawable] itself. Code shared between
 * platforms uses [loadIconPng], which is this icon as PNG bytes.
 *
 * Returns `null` when the app has no [UpiApp.packageName], is no longer
 * installed, or Core's `HostApp` has no Application or Activity to ask with.
 * It is also `null` for a package that doesn't handle `upi://pay`: this gives
 * the icon of a UPI app, as [com.lokalapps.sdk.payment.LokalPaymentSdk.installedUpiApps]
 * lists them, and of no other app, whatever [UpiApp] it is called on. Each call
 * returns a new [Drawable], read from the system again.
 */
fun UpiApp.loadIcon(): Drawable? {
    val packageName = packageName ?: return null
    val packageManager = hostContext()?.packageManager ?: return null
    return runCatching {
        if (packageManager.handlesUpiPay(packageName)) packageManager.getApplicationIcon(packageName) else null
    }.getOrNull()
}

/** Whether [packageName] has an Activity for `upi://pay`: one question to the system about one package. */
private fun PackageManager.handlesUpiPay(packageName: String): Boolean {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("upi://${UpiAction.PAY.host}")).setPackage(packageName)
    val handlers = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
    } else {
        @Suppress("DEPRECATION")
        queryIntentActivities(intent, 0)
    }
    return handlers.isNotEmpty()
}

actual fun UpiApp.loadIconPng(): ByteArray? {
    val context = hostContext() ?: return null
    val icon = loadIcon() ?: return null
    return runCatching {
        // A launcher icon is often an adaptive one with no size of its own, so it is drawn at a fixed side.
        val side = (ICON_DP * context.resources.displayMetrics.density).toInt()
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        icon.setBounds(0, 0, side, side)
        icon.draw(Canvas(bitmap))
        ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            bitmap.recycle()
            out.toByteArray()
        }
    }.getOrNull()
}

actual fun UpiApp.iconFileUri(): String? {
    val packageName = packageName ?: return null
    val context = hostContext() ?: return null
    val png = loadIconPng() ?: return null
    return runCatching {
        val directory = File(context.cacheDir, ICON_DIR).apply { mkdirs() }
        val file = File(directory, "$packageName.png")
        // The URI of an earlier call may be in use, so the file is never written in place: the PNG is written
        // whole beside it and then takes its name, which a reader sees as the old file or the new one.
        val written = File.createTempFile(packageName, ".tmp", directory)
        try {
            written.writeBytes(png)
            check(written.renameTo(file)) { "couldn't put the icon in place" }
        } finally {
            written.delete()
        }
        Uri.fromFile(file).toString()
    }.getOrNull()
}
