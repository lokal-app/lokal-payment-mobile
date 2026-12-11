package com.lokalapps.sdk.payment.upiintent

import com.lokalapps.sdk.payment.upi.UpiAction

/**
 * The unverified status a UPI app reported back through the intent result,
 * folded into [com.lokalapps.sdk.payment.model.PaymentResult.Pending]'s blob
 * under `client_hint` for UX only. Never authoritative: a [SUCCESS] hint can
 * still resolve to a failed payment and, more dangerously, a [FAILURE]/[UNKNOWN]
 * hint can still resolve to a debited, successful one — only the host's backend
 * status check decides. [UNKNOWN] covers the common case where the app returns
 * nothing parseable (empty/null response). Internal to this module: it
 * is not part of the public [com.lokalapps.sdk.payment.model.PaymentResult].
 */
internal enum class ClientStatus {
    SUCCESS,
    FAILURE,
    UNKNOWN,
}

/**
 * Extracts a single query param from either a full `upi://…?a=1&b=2` URL or a
 * bare `a=1&b=2` query string (the UPI intent response string has no leading
 * `?`). Key match is case-insensitive so it copes with apps that vary casing
 * (`Status` vs `status`). Returns null if absent. No platform URL parser needed
 * — this stays in commonMain and is unit-testable.
 */
internal fun String.upiParam(key: String): String? {
    val query = if ('?' in this) substringAfter('?') else this
    return query.split('&').firstNotNullOfOrNull { pair ->
        val eq = pair.indexOf('=')
        if (eq > 0 && pair.substring(0, eq).equals(key, ignoreCase = true)) {
            pair.substring(eq + 1)
        } else {
            null
        }
    }
}

/**
 * Maps the `Status` a UPI app reported in its Android intent response to a
 * [ClientStatus] hint. This is UX flavor only and never authoritative (see
 * [ClientStatus]): a null/empty/unparseable response — the common case, since
 * many apps return nothing — is [ClientStatus.UNKNOWN], as are non-terminal
 * values like `SUBMITTED`/`PENDING`.
 */
internal fun parseClientStatus(response: String?): ClientStatus =
    when (response?.upiParam("Status")?.uppercase()) {
        "SUCCESS" -> ClientStatus.SUCCESS
        "FAILURE", "FAIL" -> ClientStatus.FAILURE
        else -> ClientStatus.UNKNOWN
    }

/**
 * Replaces the leading `upi://` of a deep link with [urlPrefix], the whole
 * app-specific start of the link, keeping host + query intact (`phonepe://`
 * turns `upi://mandate?…` into `phonepe://mandate?…`; `credpay://upi/` turns
 * `upi://pay?…` into `credpay://upi/pay?…`). Used on iOS once an app is chosen,
 * since iOS has no OS chooser and needs the app's own link to route
 * deterministically. The prefix is the detected app's
 * [com.lokalapps.sdk.payment.upi.UpiApp.urlScheme], or the backend's
 * [AllowedApp.urlScheme] when the order sends it in the long form. Returns the
 * string unchanged if it has no `://`.
 */
internal fun String.withUpiUrlPrefix(urlPrefix: String): String {
    val schemeSep = indexOf("://")
    return if (schemeSep >= 0) urlPrefix + substring(schemeSep + 3) else this
}

/**
 * The bare scheme of a `url_scheme` value in either form it comes in: `credpay`
 * for both `credpay` and `credpay://upi/`. It is what identifies the app — the
 * key the allow-list is matched on and the name reported with a Pending result.
 */
internal fun String.upiSchemeName(): String = substringBefore("://")

/** Whether a `url_scheme` value is the long form, carrying the app's link start and not just its scheme. */
internal fun String.isUpiUrlPrefix(): Boolean = "://" in this

/**
 * Whether a backend-supplied long-form [AllowedApp.urlScheme] can be used as is: it
 * must start with a valid URL scheme (RFC 3986: a letter, then letters, digits,
 * `+`, `-` or `.`) and end on a boundary (`credpay://` or `credpay://upi/`),
 * since the UPI host is appended directly after it. Anything else is ignored in
 * favour of the SDK's own link shape for that app.
 */
internal fun String.isUsableUpiUrlPrefix(): Boolean {
    val scheme = substringBefore("://", "")
    return scheme.isNotEmpty() &&
        scheme.first().isAsciiLetter() &&
        scheme.all { it.isAsciiLetter() || it in '0'..'9' || it in "+-." } &&
        endsWith("/")
}

private fun Char.isAsciiLetter(): Boolean = this in 'a'..'z' || this in 'A'..'Z'

/**
 * The [UpiAction] a `upi://…` deep link asks for, read from its host
 * (`upi://mandate?…` is [UpiAction.MANDATE]). Null for a host that is neither,
 * which callers treat as "don't filter apps by action".
 */
internal fun String.upiAction(): UpiAction? {
    val host = substringAfter("://", "").substringBefore('?').substringBefore('/')
    return UpiAction.entries.firstOrNull { it.host.equals(host, ignoreCase = true) }
}

/**
 * True only for the generic `upi://…` scheme — an ambiguous target that needs
 * app selection. False when the deep link already names a specific app
 * (`phonepe://…`, `tez://…`), which should be opened directly with no chooser.
 * Used on iOS to decide whether to present the in-SDK picker at all.
 */
internal fun String.isGenericUpiScheme(): Boolean =
    substringBefore("://", "").equals("upi", ignoreCase = true)
