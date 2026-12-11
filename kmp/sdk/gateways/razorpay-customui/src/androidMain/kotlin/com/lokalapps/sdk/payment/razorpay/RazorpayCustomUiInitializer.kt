package com.lokalapps.sdk.payment.razorpay

import android.content.Context
import androidx.startup.Initializer
import com.lokalapps.sdk.payment.PaymentGatewayHandler
import com.lokalapps.sdk.core.app.SdkInitializer

/**
 * AndroidX App Startup hook that registers [RazorpayCustomUiGatewayHandler] with zero
 * host code: returning the object from [start] references it, running its
 * `init` block, which registers it with LokalPaymentSdk. Declared via a
 * manifest `<meta-data>` merged into App Startup's single provider — no
 * per-module authority. Runs synchronously at process start, after
 * Core's `HostApp` is installed. (This gateway is Android-only: on iOS,
 * `RazorpayCustomUiEagerInit.kt` registers it as unavailable.)
 */
class RazorpayCustomUiInitializer : SdkInitializer<PaymentGatewayHandler>() {

    override fun start(context: Context): PaymentGatewayHandler = RazorpayCustomUiGatewayHandler

    /** Declared on the hook itself, not inherited: AndroidX Startup's lint reads it from this class. */
    override fun dependencies(): List<Class<out Initializer<*>>> = emptyList()
}
