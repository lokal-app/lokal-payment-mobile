package com.lokalapps.sdk.payment.juspay

import kotlinx.serialization.json.JsonObject

/** Absorbs Juspay's event callback so the host never implements a Juspay interface (rule 8 of docs/adding-a-new-gateway.md). */
internal interface JuspayResultListener {
    /**
     * Non-terminal, optional: at most one call per pay(), always before [onResult], meaning
     * HyperSDK's own UI has taken over (maps to [com.lokalapps.sdk.payment.model.PaymentGatewayEvent.GatewayUi.Presented]).
     * Default no-op since not every platform actual calls it - iOS shows its own internal loader
     * and hides it on this same underlying event without needing to tell the host.
     */
    fun onUiPresented() {}

    /** Terminal: exactly one call per pay(), maps to exactly one PaymentResult. */
    fun onResult(data: JsonObject)

    /**
     * Terminal, instead of [onResult]: HyperSDK was torn down under a payment in flight, so no
     * `process_result` will ever arrive and the payment's real state is unknown. Android only -
     * iOS never tears its `HyperServices` down.
     */
    fun onTornDown()
}

/**
 * One long-lived instance per [com.lokalapps.sdk.payment.juspay.JuspayGatewayHandler]
 * (contrast Razorpay's per-pay() client) — HyperSDK is stateful and initiated
 * once, then reused for every process(). No onBackPressed(): hosts never forward
 * back presses — the Android actual routes them to HyperSDK itself while its
 * payment UI is up, and iOS has no such API.
 *
 * Neither platform actual takes a host-supplied handle: Android auto-tracks
 * the current Activity (see Core's `HostApp`), iOS
 * looks up the topmost UIViewController fresh whenever HyperSDK needs one.
 */
internal interface JuspayClient {
    val isInitialised: Boolean

    /**
     * True from the moment an initiate fails, by HyperSDK's own `initiate_result` or by going
     * silent for [INITIATE_TIMEOUT], until a later one succeeds. Read from any thread.
     */
    val initiateFailed: Boolean

    /** Idempotent; safe to call again on resume. */
    fun initiate(initPayload: JsonObject)

    /** Runs a payment. If not yet initialised, the actual queues/handles the handshake. */
    fun process(processPayload: JsonObject)
    fun setResultListener(listener: JuspayResultListener?)

    /**
     * Clears [listener] only if it is still the active one, so a stale
     * pay() flow's teardown can't remove a newer pay()'s listener.
     */
    fun clearResultListener(listener: JuspayResultListener)
}

/**
 * [tenantId] is iOS-only; Android ignores it (see [com.lokalapps.sdk.payment.juspay.JuspaySdk.configure]'s
 * kdoc). Neither actual takes a clientId: Android reads it implicitly from the host's
 * Gradle-plugin-injected config, and iOS's actual resolves it itself at runtime from the
 * bundled `LokalJuspayConfig.json`, which the host-contributor generates — no host code ever
 * passes one.
 */
internal expect fun createJuspayClient(tenantId: String): JuspayClient
