package com.lokalapps.sdk.payment.upi

import com.lokalapps.sdk.payment.json.toJsonObject
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray

/**
 * A UPI-capable payment app detected on the device by
 * [com.lokalapps.sdk.payment.LokalPaymentSdk.installedUpiApps].
 *
 * The two identifiers are platform-specific and mutually exclusive — which one
 * is populated tells you which platform produced the result:
 *
 * - **Android** discovers apps dynamically (every app that can handle
 *   `upi://pay`), so [packageName] is set and [urlScheme] is `null`. Feed
 *   [packageName] to a gateway that takes a UPI app package (e.g. Razorpay
 *   Custom UI's `upi_app_package_name`).
 * - **iOS** can't enumerate apps; it probes a curated set of known UPI URL
 *   schemes, so [urlScheme] is set and [packageName] is `null`. The value is
 *   the start of the app's own UPI deep link, not the bare scheme — see
 *   [urlScheme].
 *
 * @property displayName human-readable app name (Android: the launcher label;
 *   iOS: the catalog name).
 * @property packageName Android application id, or `null` on iOS.
 * @property urlScheme on iOS, the start of the app's own UPI deep link: its URL
 *   scheme, `://`, and any path the app nests the UPI link under (`phonepe://`,
 *   `tez://upi/`, `credpay://upi/`). It replaces the `upi://` of a UPI intent
 *   URL, so `upi://pay?…` opens Google Pay as `tez://upi/pay?…`. Apps differ in
 *   that path, which is why it is part of the value. The part before `://` is
 *   the scheme the app is detected by. The UPI intent gateway's `allowed_apps`
 *   takes this same value in `url_scheme`. `null` on Android.
 * @property supports the UPI links the app takes: a one-time payment
 *   ([UpiAction.PAY]), an AutoPay mandate ([UpiAction.MANDATE]), or both. Android
 *   reads it from the OS — which installed apps declare a handler for
 *   `upi://pay` and for `upi://mandate` — so it is a declaration by the app, not
 *   a guarantee the user's bank allows it. iOS can't ask, so it comes from the
 *   SDK's catalog, where an app is marked for mandates only once that is known.
 *   Deliberately has no default: a property equal to its default is left out by
 *   any `Json` that doesn't set `encodeDefaults`, which would drop the key for
 *   exactly the pay-only apps.
 */
@Serializable
data class UpiApp(
    @SerialName("display_name") val displayName: String,
    @SerialName("package_name") val packageName: String?,
    @SerialName("url_scheme") val urlScheme: String?,
    @SerialName("supports") val supports: List<UpiAction>,
)

/**
 * What a UPI link asks an app to do, named by the link's host: `upi://pay` is a
 * one-time payment, `upi://mandate` sets up AutoPay. An app that takes one does
 * not necessarily take the other — see [UpiApp.supports].
 *
 * @property host the UPI link host for this action, also its JSON value.
 */
@Serializable
enum class UpiAction(val host: String) {
    @SerialName("pay") PAY("pay"),
    @SerialName("mandate") MANDATE("mandate"),
}

/**
 * These apps as a JSON array, each object keyed like [UpiApp]'s `@SerialName`s
 * (`display_name`, `package_name`, `url_scheme`, `supports`), for a host to
 * forward [com.lokalapps.sdk.payment.LokalPaymentSdk.installedUpiApps] to its
 * backend as is. One app alone converts with
 * [com.lokalapps.sdk.payment.json.toJsonObject].
 */
fun List<UpiApp>.toJsonArray(): JsonArray = JsonArray(map { it.toJsonObject() })

/**
 * Detects UPI apps installed on the current device. Backed per platform:
 * Android queries [android.content.pm.PackageManager] for `upi://pay`
 * handlers; iOS probes a curated scheme catalog via `UIApplication.canOpenURL`.
 */
internal expect fun detectInstalledUpiApps(): List<UpiApp>
