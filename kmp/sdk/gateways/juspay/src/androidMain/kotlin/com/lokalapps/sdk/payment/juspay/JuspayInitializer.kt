package com.lokalapps.sdk.payment.juspay

import android.content.Context
import androidx.startup.Initializer
import com.lokalapps.sdk.payment.PaymentGatewayHandler
import com.lokalapps.sdk.core.app.SdkInitializer

/**
 * AndroidX App Startup hook that registers [JuspayGatewayHandler] with zero host code:
 * returning the object from [start] references it, running its `init` block,
 * which registers it with LokalPaymentSdk. Declared via a manifest
 * `<meta-data>` merged into App Startup's single provider — no per-module
 * authority. Runs synchronously at process start, with Core's `HostApp` already installed.
 * (iOS gets the same
 * zero-host-code startup via `JuspayEagerInit.kt`.) Registration alone doesn't
 * make Juspay payable yet — the host's [JuspaySdk.configure] call is still
 * required.
 */
class JuspayInitializer : SdkInitializer<PaymentGatewayHandler>() {

    override fun start(context: Context): PaymentGatewayHandler = JuspayGatewayHandler

    /** Declared on the hook itself, not inherited: AndroidX Startup's lint reads it from this class. */
    override fun dependencies(): List<Class<out Initializer<*>>> = emptyList()
}
