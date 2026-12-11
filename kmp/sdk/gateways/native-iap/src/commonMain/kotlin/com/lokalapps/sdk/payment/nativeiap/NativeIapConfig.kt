package com.lokalapps.sdk.payment.nativeiap

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Parsed from the order's gateway_checkout_config when gateway_checkout is NATIVE_IAP.
 * [productId] is the store's own product identifier (the App Store product
 * id) — it lives in gateway_checkout_config
 * itself specifically so this module never has to reach into the app's own
 * order/package model for it. [appAccountToken] is StoreKit 2's purchase-correlation
 * UUID.
 */
@Serializable
internal data class NativeIapConfig(
    @SerialName("product_id") val productId: String,
    @SerialName("app_account_token") val appAccountToken: String? = null,
)
