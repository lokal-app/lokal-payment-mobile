package com.lokalapps.sdk.payment.upiintent

import com.lokalapps.sdk.payment.upi.UpiApp
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Parsed from the order's gateway_checkout_config when gateway_checkout is
 * [com.lokalapps.sdk.payment.model.PaymentGateway.UPI_INTENT].
 *
 * [intentUrl] is the ready-to-launch `upi://…` deep link the backend built and
 * signed (a one-time `upi://pay` or an AutoPay `upi://mandate` — this module
 * never inspects or reshapes it). [txnRef] is the merchant transaction
 * reference the host will poll its backend on; it's optional here because the
 * same value is also present in the URL's `tr` query param — see
 * [resolveTxnRef]. [allowedApps] optionally restricts the in-SDK chooser to a
 * backend-curated set of UPI apps — see [AllowedApp] and [toChooserApps]; a
 * single entry pins one app and skips the chooser entirely — see [pinnedBy].
 */
@Serializable
internal data class UpiIntentConfig(
    @SerialName("intent_url") val intentUrl: String,
    @SerialName("txn_ref") val txnRef: String? = null,
    @SerialName("allowed_apps") val allowedApps: List<AllowedApp> = emptyList(),
)

/**
 * One entry in [UpiIntentConfig.allowedApps]: a backend-supplied UPI app the
 * chooser is allowed to offer. The backend is the source of truth for the ids,
 * so the SDK hardcodes/guesses nothing. Each platform reads only the id it
 * understands — Android matches [packageName] against dynamically-discovered
 * apps; iOS matches [urlScheme] against its detection catalog — which is why one
 * payload serves both (see [restrictToAllowed]).
 *
 * [displayName] is the label the chooser shows for the app. Left out or blank,
 * the chooser shows the label from the device: on Android the app's own, in the
 * phone's language; on iOS the name in the SDK's catalog, which only an SDK
 * release can change. So the backend can name an app, or correct a name, with
 * no release. It has the same key as [UpiApp.displayName], `display_name`, so an
 * entry can be an app from `installedUpiApps()` sent back as it is.
 *
 * [urlScheme] comes in two forms. The short form is the bare scheme (`credpay`):
 * it only identifies the app, and the SDK opens it with its own link shape. The
 * long form is the start of the app's own deep link (`credpay://upi/`), the
 * same value `installedUpiApps()` reports on iOS: the part before `://` still
 * identifies the app, and the whole value replaces the `upi://` of the intent
 * URL, so it opens `credpay://upi/pay?…`. Every UPI app picks its own iOS link
 * shape, so the long form lets the backend correct one without an SDK release.
 * A long form that names no valid scheme or doesn't end in `/` is not used to
 * open the app (see [rejectedUrlSchemes]). Android launches by package and
 * never reads it.
 */
@Serializable
internal data class AllowedApp(
    @SerialName("display_name") val displayName: String? = null,
    @SerialName("package_name") val packageName: String? = null,
    @SerialName("url_scheme") val urlScheme: String? = null,
    @SerialName("logo_url") val logoUrl: String? = null,
)

/**
 * A detected [UpiApp] paired with the optional backend [logoUrl] from its
 * matching [AllowedApp] — the unit the in-SDK chooser renders. When [logoUrl] is
 * null (no allow-list, or the entry carried none) each platform falls back to
 * its own default icon: Android the OS launcher icon, iOS a monogram letter.
 * [app]'s `urlScheme` is the link start iOS opens it with: the SDK's own, or
 * the matching entry's when the backend sent a usable long form. [app]'s
 * `displayName` is the label the chooser shows: the matching entry's when the
 * backend sent one, otherwise the device's.
 */
internal data class UpiChooserApp(
    val app: UpiApp,
    val logoUrl: String?,
)

/**
 * The transaction reference to carry out on [com.lokalapps.sdk.payment.model.PaymentResult.Pending]:
 * prefer the explicit [UpiIntentConfig.txnRef] sibling field, else pull the
 * UPI-spec `tr` param out of the launch URL. Falls back to "" if neither is
 * present — the host already holds its own reference from order creation, so
 * this is only a correlation convenience, never load-bearing.
 */
internal fun UpiIntentConfig.resolveTxnRef(): String =
    txnRef ?: intentUrl.upiParam("tr") ?: ""

/**
 * Restricts a list of detected [UpiApp]s to the backend-supplied [allowed] set
 * and pairs each survivor with that entry's [AllowedApp.logoUrl]. When the
 * entry's `url_scheme` is a usable long form it replaces the app's own
 * [UpiApp.urlScheme], which is how the backend decides the link iOS opens. When
 * the entry has a `display_name` that isn't blank, it replaces the app's own
 * [UpiApp.displayName], which is how the backend decides the label. An empty
 * [allowed] means "no restriction" — every app passes through as detected, with
 * a null logo.
 *
 * The match works on both platforms without per-platform branching because a
 * detected [UpiApp] carries exactly one id: Android apps have only
 * [UpiApp.packageName] (matched against the allow-list's `package_name`s) and
 * iOS apps have only [UpiApp.urlScheme] (matched against its `url_scheme`s). The
 * other field is `null`, and neither lookup map has a null key, so each platform
 * effectively resolves on its own id.
 *
 * Schemes are compared by [upiSchemeName], the part before `://`, so a short
 * `credpay` and a long `credpay://upi/` name the same app on either side.
 */
internal fun List<UpiApp>.toChooserApps(allowed: List<AllowedApp>): List<UpiChooserApp> {
    if (allowed.isEmpty()) return map { UpiChooserApp(it, logoUrl = null) }
    val byPackage = allowed.filter { it.packageName != null }.associateBy { it.packageName }
    val byScheme = allowed.filter { it.urlScheme != null }.associateBy { it.urlScheme?.upiSchemeName() }
    return mapNotNull { app ->
        val match = byPackage[app.packageName]
            ?: byScheme[app.urlScheme?.upiSchemeName()]
            ?: return@mapNotNull null
        val backendLinkStart = match.urlScheme?.takeIf { it.isUpiUrlPrefix() && it.isUsableUpiUrlPrefix() }
        val backendLabel = match.displayName?.trim()?.takeIf { it.isNotEmpty() }
        UpiChooserApp(
            app = app.copy(
                displayName = backendLabel ?: app.displayName,
                urlScheme = backendLinkStart ?: app.urlScheme,
            ),
            logoUrl = match.logoUrl,
        )
    }
}

/**
 * The [UpiIntentConfig.allowedApps] entries whose [AllowedApp.urlScheme] is a
 * long form that can't be used to open the app (see [isUsableUpiUrlPrefix]).
 * Such an app is still offered when its scheme matches, opened with the SDK's
 * own link shape, so the rejection is invisible on the device — the caller
 * reports it.
 */
internal fun UpiIntentConfig.rejectedUrlSchemes(): List<AllowedApp> =
    allowedApps.filter { app ->
        app.urlScheme?.let { it.isUpiUrlPrefix() && !it.isUsableUpiUrlPrefix() } == true
    }

/**
 * The one app the backend pinned by sending exactly one [allowed] entry, taken
 * from this list of installed apps already restricted by [toChooserApps]. Non-null
 * means "open this app directly, no chooser" — the backend's way to offer a
 * "Pay with PhonePe" button while still sending the generic `upi://` link, so
 * Android launches with `setPackage` and iOS rewrites the scheme, the same
 * mechanics the chooser uses. Null when the allow-list is empty or has several
 * entries (the chooser decides) — and also when the pinned app isn't installed,
 * which the caller has already turned into a Failure.
 */
internal fun List<UpiChooserApp>.pinnedBy(allowed: List<AllowedApp>): UpiChooserApp? =
    if (allowed.size == 1) firstOrNull() else null
