package com.lokalapps.sdk.payment.juspay

import com.lokalapps.sdk.core.logging.Log
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** Juspay India's shared tenant. */
internal const val DEFAULT_TENANT_ID = "juspayindia"

/**
 * The `:juspay` module's entire host-facing API: one [configure] call. Everything else about this
 * gateway — registration, readiness, the HyperSDK client, running a payment — is
 * [JuspayGatewayHandler]'s job and `internal`, reached by the SDK through
 * [com.lokalapps.sdk.payment.LokalPaymentSdk]'s registry rather than by the host.
 *
 * Kept as a separate public object rather than making the handler itself public for two reasons:
 * hosts shouldn't have to know the SDK models gateways as handlers, and a public handler would drag
 * [JuspayConfig] — a backend wire format — into the public API, since
 * [com.lokalapps.sdk.payment.TypedPaymentGatewayHandler] puts its config type in member
 * signatures.
 *
 * This object holds no state and needs no startup trigger; the handler's registering `init` block
 * is what `JuspayInitializer` (Android) and `JuspayEagerInit.kt` (iOS) run at process start.
 */
object JuspaySdk {

    /**
     * Initiates HyperSDK with [initPayload]. Required before a Juspay payment can run —
     * registration alone only means the module is present — and safe to call again, e.g. on
     * resume or when the payload changes, to refresh HyperSDK's cached init payload. Call it
     * once at app startup; the same call serves both platforms. Until it has run,
     * `LokalPaymentSdk.gatewayStatus()` reports Juspay as
     * [com.lokalapps.sdk.payment.model.GatewayReadiness.NotReady] and a payment fails
     * gracefully with `juspay_not_initialized` rather than crashing.
     *
     * HyperSDK initiates in the background, and this call returns before it has. When the
     * initiate fails, or HyperSDK gives no answer for 30 seconds (as it can for a payload it
     * can't use), `gatewayStatus()` reports Juspay as `NotReady` with `juspay_initiate_failed`,
     * until a later initiate succeeds. Calling this again starts one. A payment made while the
     * failure stands fails at once with `juspay_initiate_failed`; one that was already waiting
     * for the initiate when it failed ends with `initiate_failed`.
     *
     * No clientId parameter — neither platform actual takes a host-supplied one. Android reads it
     * implicitly from the host's Gradle-plugin-injected config; iOS resolves it itself at runtime
     * from the bundled `LokalJuspayConfig.json` (see `IOSJuspayClient`). [tenantId] defaults to
     * Juspay India's shared tenant and is honored from the first
     * call only. Hosts never forward back presses: on Android the SDK routes them to HyperSDK
     * itself while its payment UI is up, and iOS has no such API.
     *
     * [initPayload] must be a JSON object, which is all HyperSDK accepts. Anything else is logged,
     * reported as a non-fatal and ignored rather than thrown, since this runs at app startup:
     * Juspay keeps its previous payload, or stays `NotReady` if it never had one.
     */
    fun configure(
        initPayload: JsonElement,
        tenantId: String = DEFAULT_TENANT_ID,
    ) {
        if (initPayload !is JsonObject) {
            val message = "[Juspay] configure() ignored: init payload is not a JSON object"
            Log.e { message }
            Log.unexpected(
                "juspay_invalid_init_payload",
                keys = mapOf(
                    "gateway" to "juspay",
                    "operation" to "configure",
                    "payload_type" to initPayload::class.simpleName.orEmpty(),
                ),
            ) { message }
            return
        }
        JuspayGatewayHandler.configure(initPayload, tenantId)
    }
}
