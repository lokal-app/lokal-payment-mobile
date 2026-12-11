package com.lokalapps.sdk.payment.upi

import platform.Foundation.NSURL
import platform.UIKit.UIApplication

/**
 * iOS actual: iOS can't enumerate installed apps, so UPI detection is limited
 * to probing a curated catalog of known UPI URL schemes via
 * [UIApplication.canOpenURL].
 *
 * Note `canOpenURL` returns `false` for any scheme the **host app** hasn't
 * declared in its `Info.plist` under `LSApplicationQueriesSchemes`, regardless
 * of whether the app is installed. Hosts must list the schemes below (or the
 * subset they care about) there for this to report anything.
 */
internal actual fun detectInstalledUpiApps(): List<UpiApp> {
    val app = UIApplication.sharedApplication
    return UPI_APP_CATALOG.mapNotNull { entry ->
        val url = NSURL(string = "${entry.scheme}://")
        if (app.canOpenURL(url)) {
            UpiApp(
                displayName = entry.displayName,
                packageName = null,
                urlScheme = "${entry.scheme}://${entry.pathPrefix}",
                supports = listOfNotNull(UpiAction.PAY, UpiAction.MANDATE.takeIf { entry.mandate }),
            )
        } else {
            null
        }
    }
}

/**
 * One known UPI app. [scheme] is what detection probes; [pathPrefix] is what sits between the
 * scheme and the UPI host in the app's own payment link — empty when the app takes the plain swap
 * (`phonepe://pay?…`), `upi/` when it nests the UPI path (`tez://upi/pay?…`). Together they are the
 * [UpiApp.urlScheme] the app is reported and opened with, so an app's link shape is decided here, in
 * the same entry that makes it detectable.
 *
 * [mandate] says the app also takes AutoPay links (`upi://mandate`); every entry takes `upi://pay`.
 * iOS can't be asked, so this is the only source of [UpiApp.supports] here.
 */
private data class UpiCatalogEntry(
    val displayName: String,
    val scheme: String,
    val pathPrefix: String = "",
    val mandate: Boolean = false,
)

/**
 * Well-known UPI apps and their iOS URL schemes — the curated probe list,
 * needed because the OS can't enumerate apps.
 *
 * A scheme only resolves if the **host app** also declares it in its
 * `Info.plist` under `LSApplicationQueriesSchemes`; otherwise `canOpenURL`
 * returns `false` regardless of whether the app is installed. Keep these
 * schemes in sync with that declaration. Schemes here match the host's declared
 * list (e.g. `slice-upi`, `navipay`), which can differ from an app's other
 * schemes.
 *
 * Give an entry a `pathPrefix` only once its link shape has been seen working on
 * a device; an unverified app keeps the plain swap. The same goes for `mandate`.
 * Until that device check, the marked entries follow gateway documentation:
 * Razorpay lists Google Pay, PhonePe and Paytm for AutoPay intent on iOS, and
 * Solidgate lists those plus CRED and BHIM as supported on iOS with a
 * `…/upi/mandate` link, which is also where the `upi/` of CRED and BHIM comes
 * from. Amazon Pay and Navi have documented mandate links but are not listed as
 * supported on iOS by either, so they stay pay-only.
 */
private val UPI_APP_CATALOG = listOf(
    UpiCatalogEntry("Google Pay", "tez", pathPrefix = "upi/", mandate = true),
    UpiCatalogEntry("PhonePe", "phonepe", mandate = true),
    UpiCatalogEntry("Paytm", "paytmmp", mandate = true),
    UpiCatalogEntry("BHIM", "bhim", pathPrefix = "upi/", mandate = true),
    UpiCatalogEntry("CRED", "credpay", pathPrefix = "upi/", mandate = true),
    UpiCatalogEntry("Amazon Pay", "amazonpay"),
    UpiCatalogEntry("WhatsApp", "whatsapp"),
    UpiCatalogEntry("MobiKwik", "mobikwik"),
    UpiCatalogEntry("slice", "slice-upi"),
    UpiCatalogEntry("Navi", "navipay"),
    UpiCatalogEntry("Jupiter", "jupiter"),
    UpiCatalogEntry("super.money", "super"),
    UpiCatalogEntry("PostPe", "postpe"),
    UpiCatalogEntry("INDmoney", "indmoney"),
    UpiCatalogEntry("Airtel Thanks", "myairtel"),
    UpiCatalogEntry("Scapia", "scapia"),
    UpiCatalogEntry("Bajaj Pay", "bajajpayupi"),
    UpiCatalogEntry("ICICI iMobile Pay", "imobileappnb"),
    UpiCatalogEntry("HDFC Bank", "hdfcbanknb"),
    UpiCatalogEntry("AU Bank", "aunb"),
)
