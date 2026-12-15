package com.lokalapps.sdk.payment.model

import com.lokalapps.sdk.payment.PaymentModuleApi
import com.lokalapps.sdk.payment.json.lenientJson
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/**
 * Per-gateway build info a host can use to spot version skew (e.g. a gateway
 * module the host forgot to bump alongside `:shared`). [moduleVersion] is
 * that gateway module's own published LokalPaymentSDK version — compare it
 * against [GatewayStatusReport.paymentSdkVersion]. [vendorSdkVersion] is the
 * underlying gateway SDK's version (Razorpay's AAR or Swift package, HyperSDK, ...), which
 * can differ by platform for the same gateway. [extras] carries anything
 * else gateway-specific worth surfacing (e.g. environment); empty by default.
 */
@Serializable
data class GatewayMetadata(
    @SerialName("module_version") val moduleVersion: String,
    @SerialName("vendor_sdk_version") val vendorSdkVersion: String,
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val extras: Map<String, String> = emptyMap(),
)

/** One entry of [GatewayStatusReport.available]. */
@Serializable
data class AvailableGateway(
    @SerialName("gateway_checkout") val gateway: PaymentGateway,
    val metadata: GatewayMetadata,
)

/**
 * One entry of [GatewayStatusReport.unavailable] — either a gateway whose
 * module is compiled in but structurally can't work on this platform (e.g.
 * Razorpay Custom UI on iOS), or one that's registered but not
 * [GatewayReadiness.Ready] yet (e.g. Juspay before `JuspaySdk.configure(...)`).
 * [reasonCode] is stable and machine-checkable (e.g. "unsupported_platform",
 * "juspay_not_initialized"); [reasonMessage] is the human-readable form for
 * logs/diagnostics UI. [metadata] is still this gateway module's own build
 * info — useful for spotting version skew even on a gateway that can't pay
 * right now.
 */
@Serializable
data class UnavailableGateway(
    @SerialName("gateway_checkout") val gateway: PaymentGateway,
    @SerialName("reason_code") val reasonCode: String,
    @SerialName("reason_message") val reasonMessage: String,
    val metadata: GatewayMetadata,
)

/**
 * Snapshot of every gateway a host can query at runtime — see
 * [com.lokalapps.sdk.payment.LokalPaymentSdk.gatewayStatus]. A gateway
 * module the host never included doesn't appear in either list. This is a
 * live readiness check, not a static build manifest — re-query it whenever
 * up-to-date readiness matters (e.g. right after calling
 * `JuspaySdk.configure(...)`) rather than caching one snapshot.
 */
@Serializable
data class GatewayStatusReport(
    @SerialName("payment_sdk_version") val paymentSdkVersion: String,
    val available: List<AvailableGateway>,
    val unavailable: List<UnavailableGateway>,
) {
    /**
     * The whole report, every gateway with its metadata and (for unavailable
     * ones) the reason, as JSON text with the backend's keys (`payment_sdk_version`,
     * `gateway_checkout`, `reason_code`, ...): to send to the backend, or to log. [PaymentGateway]
     * values encode as their [PaymentGateway.code] (e.g. `"juspay"`). The React
     * Native package's `GatewayStatusReport.toJson(report)` gives the same keys.
     */
    fun toJson(): String = lenientJson.encodeToString(this)
}

/**
 * A [com.lokalapps.sdk.payment.PaymentGatewayHandler]'s own answer to "can
 * you actually process a payment right now?" — checked live on every
 * [com.lokalapps.sdk.payment.LokalPaymentSdk.gatewayStatus] call, unlike
 * [UnavailableGateway] registration (structural, decided once at process
 * start for platforms the handler never exists on at all). [NotReady] is for
 * a handler that exists but still needs host-supplied setup, e.g. Juspay
 * before `JuspaySdk.configure(...)`.
 */
@PaymentModuleApi
sealed interface GatewayReadiness {
    @PaymentModuleApi
    data object Ready : GatewayReadiness
    @PaymentModuleApi
    data class NotReady(val reasonCode: String, val reasonMessage: String) : GatewayReadiness
}

/**
 * A static, declared-once capability of a payment gateway. The SDK reads a handler's
 * [com.lokalapps.sdk.payment.PaymentGatewayHandler.capabilities] to drive gateway-agnostic
 * behavior; a gateway that declares none falls back to the SDK's default handling. Modeled as a
 * `Set` so it grows as new cross-gateway behaviors appear.
 */
@PaymentModuleApi
enum class GatewayCapability {
    /**
     * Flow start is not when this gateway's UI actually appears, so it reports the
     * [PaymentGatewayEvent.GatewayUi.Presented] moment itself, precisely. Two shapes today: a
     * gateway that renders in-place inside the host's own view (Juspay's HyperSDK Fragment), and
     * one with slow async work ahead of its UI (`:native-iap` resolving the product with the App
     * Store before StoreKit's sheet can come up). For a
     * gateway *without* this capability the SDK brackets the [PaymentGatewayEvent.GatewayUi]
     * lifecycle by default — emitting [PaymentGatewayEvent.GatewayUi.Presented] 500 ms after flow start
     * (not at all when the terminal arrives sooner) and
     * [PaymentGatewayEvent.GatewayUi.Dismissed] before the terminal — so every gateway produces the
     * pair. A self-reporting gateway emits its own precise Presented and the SDK only pairs the
     * Dismissed.
     */
    SELF_REPORTS_UI,
}
