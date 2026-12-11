package com.lokalapps.sdk.payment.shared

import com.lokalapps.sdk.payment.host.LokalGatewayHostAndroidContributor
import com.lokalapps.sdk.core.buildtools.LokalSdkHostAndroidAdapter
import com.lokalapps.sdk.core.buildtools.LokalSdkHostAndroidExtension
import org.gradle.api.Project
import java.util.ServiceLoader

/**
 * Payment's hook into Core's Android host plugin (`com.lokalapps.sdk.core.host-android`),
 * found by ServiceLoader whenever a host applies that plugin to a module. It registers every
 * Payment gateway's [LokalGatewayHostAndroidContributor] under the Payment Maven group; Core
 * then calls each one on the `com.android.application` module only when the app ships that
 * gateway (Juspay applying `hypersdk.plugin` and forwarding its merchant client id, …).
 */
class PaymentHostAndroidAdapter : LokalSdkHostAndroidAdapter {

    override fun attach(project: Project, host: LokalSdkHostAndroidExtension) {
        val contributors = ServiceLoader.load(
            LokalGatewayHostAndroidContributor::class.java,
            PaymentHostAndroidAdapter::class.java.classLoader,
        ).toList()
        host.register(PaymentHostContributions.SDK_GROUP, contributors)
    }
}
