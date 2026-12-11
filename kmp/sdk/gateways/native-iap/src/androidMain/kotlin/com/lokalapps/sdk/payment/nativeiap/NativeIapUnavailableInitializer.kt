package com.lokalapps.sdk.payment.nativeiap

import android.content.Context
import androidx.startup.Initializer
import com.lokalapps.sdk.payment.LokalPaymentSdk
import com.lokalapps.sdk.payment.model.GatewayMetadata
import com.lokalapps.sdk.payment.model.PaymentGateway
import com.lokalapps.sdk.core.app.SdkInitializer

/**
 * Native IAP has no Android implementation: Play Billing is not supported.
 * Registers [PaymentGateway.NATIVE_IAP] as unavailable at process start
 * (mirrors RazorpayCustomUiEagerInit.kt's iOS-side registration, just on the
 * opposite platform) so a host discovers the reason via
 * LokalPaymentSdk.gatewayStatus() instead of only at pay() time.
 *
 * [start] returns nothing: there's no PaymentGatewayHandler to hand back, just
 * an unavailable-registration side effect.
 */
class NativeIapUnavailableInitializer : SdkInitializer<Unit>() {

    override fun start(context: Context) {
        LokalPaymentSdk.registerUnavailable(
            gateway = PaymentGateway.NATIVE_IAP,
            reasonCode = "unsupported_platform",
            reasonMessage = "In-app purchase isn't supported on Android.",
            metadata = GatewayMetadata(moduleVersion = MODULE_VERSION, vendorSdkVersion = "unsupported"),
        )
    }

    /** Declared on the hook itself, not inherited: AndroidX Startup's lint reads it from this class. */
    override fun dependencies(): List<Class<out Initializer<*>>> = emptyList()
}
