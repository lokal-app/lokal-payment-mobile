package com.lokalapps.sdk.payment.juspay

/**
 * The underlying HyperSDK version this module was built against — differs
 * by platform (Android AAR vs. iOS Swift package), see the generated
 * `.android.kt`/`.ios.kt` actuals for the current values.
 */
internal expect val VENDOR_SDK_VERSION: String
