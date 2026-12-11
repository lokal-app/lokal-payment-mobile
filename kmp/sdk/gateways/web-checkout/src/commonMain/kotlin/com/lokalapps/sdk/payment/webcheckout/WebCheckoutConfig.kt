package com.lokalapps.sdk.payment.webcheckout

import com.lokalapps.sdk.payment.webview.TrustedWebHost
import com.lokalapps.sdk.payment.webview.trustedWebHostOf
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Parsed from the order's gateway_checkout_config when gateway_checkout is
 * [com.lokalapps.sdk.payment.model.PaymentGateway.WEB_CHECKOUT].
 *
 * [gatewayUrl] is the fully-built, ready-to-open hosted-gateway URL the backend
 * assembled — checkoutUrl-encoding, provider, and base domain are all decided
 * upstream. The SDK opens it verbatim
 * and never assembles URLs or holds environment domains. The payment provider
 * is opaque, encoded inside this URL by the backend.
 */
@Serializable
internal data class WebCheckoutConfig(
    @SerialName("gateway_url") val gatewayUrl: String,
)

/**
 * Validates [url] as an absolute HTTPS checkout URL and returns its normalized
 * scheme/host identity. The identity authorizes only the checkout host's pages
 * to call the native bridge; provider redirects remain navigable but cannot
 * report native payment events. Invalid input fails closed. Kept as a named
 * gateway seam so a future production/staging host allowlist can be enforced
 * here without leaking that policy into the generic `:webview` module.
 */
internal fun checkoutBridgeHost(url: String): TrustedWebHost? = trustedWebHostOf(url)
