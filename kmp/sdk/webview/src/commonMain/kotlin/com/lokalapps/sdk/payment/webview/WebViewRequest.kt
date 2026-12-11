package com.lokalapps.sdk.payment.webview

import com.lokalapps.sdk.payment.PaymentModuleApi

/**
 * What a [WebViewSession] should load. Kept a sealed hierarchy (not a bare URL
 * string) so other load shapes a web payment flow may need — inline HTML, a
 * form POST — can be added later without changing [WebViewSession.load].
 */
@PaymentModuleApi
sealed interface WebViewRequest {

    /** Loads [url], optionally with extra request [headers]. */
    @PaymentModuleApi
    data class Url(
        val url: String,
        val headers: Map<String, String> = emptyMap(),
    ) : WebViewRequest
}
