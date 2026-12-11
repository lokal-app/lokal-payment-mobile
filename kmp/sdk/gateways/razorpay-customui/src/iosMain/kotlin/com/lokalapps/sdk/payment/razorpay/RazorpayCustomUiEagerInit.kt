@file:OptIn(ExperimentalStdlibApi::class)

package com.lokalapps.sdk.payment.razorpay

import com.lokalapps.sdk.payment.LokalPaymentSdk
import com.lokalapps.sdk.payment.customui.MODULE_VERSION
import com.lokalapps.sdk.payment.model.GatewayMetadata
import com.lokalapps.sdk.payment.model.PaymentGateway
import kotlin.native.EagerInitialization

/**
 * ⚠️ LOAD-BEARING "UNUSED" PROPERTY — DO NOT DELETE.
 *
 * This gateway's Razorpay Custom UI flow (Razorpay.submit()) has no iOS
 * implementation — see this module's build.gradle.kts.
 * `@EagerInitialization` makes this property initialize
 * before `main()` (mirrors RazorpayCheckoutEagerInit.kt), registering
 * [PaymentGateway.RAZORPAY_CUSTOM_UI] as unavailable here so a host can
 * discover the reason via `LokalPaymentSdk.gatewayStatus()` instead of only
 * finding out at pay() time. vendorSdkVersion is "unsupported" rather than a
 * real version — there is no vendor SDK on this platform to version.
 */
@Suppress("DEPRECATION", "unused")
@EagerInitialization
private val eagerUnavailableRegistration = LokalPaymentSdk.registerUnavailable(
    gateway = PaymentGateway.RAZORPAY_CUSTOM_UI,
    reasonCode = "unsupported_platform",
    reasonMessage = "Razorpay Custom UI is Android-only; not available on iOS.",
    metadata = GatewayMetadata(moduleVersion = MODULE_VERSION, vendorSdkVersion = "unsupported"),
)
