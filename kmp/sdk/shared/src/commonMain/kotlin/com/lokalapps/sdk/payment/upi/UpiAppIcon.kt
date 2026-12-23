package com.lokalapps.sdk.payment.upi

/**
 * This UPI app's launcher icon as the bytes of a square PNG, for a host that
 * draws its own list of [com.lokalapps.sdk.payment.LokalPaymentSdk.installedUpiApps]
 * from code shared between platforms. It is the icon the UPI intent gateway's
 * own chooser shows when the backend sends no logo.
 *
 * **Android** reads the icon from the system. **iOS** has no way to read
 * another app's icon, so this returns `null` there and a host shows logos of
 * its own (its backend's, usually).
 *
 * The icon is not a property of [UpiApp] on purpose: the app list goes to the
 * backend as it is, and an image has no place in that.
 *
 * Returns `null` when there is no icon to give: on iOS, for an app with no
 * [UpiApp.packageName], for one no longer installed, or on Android before
 * Core's `HostApp` has an Application or Activity to ask with. Each call reads
 * the icon again.
 */
expect fun UpiApp.loadIconPng(): ByteArray?

/**
 * [loadIconPng] written to a file in the app's cache directory, as that file's
 * `file://` URI: for a host whose UI takes an image by its address and not its
 * bytes, as a React Native `<Image>` does. Each call writes the file again, to
 * the same path for the same app, and replaces it whole, so a URI from an
 * earlier call never names a half-written file.
 *
 * Returns `null` wherever [loadIconPng] does, so always on iOS, and when the
 * file can't be written.
 */
expect fun UpiApp.iconFileUri(): String?
