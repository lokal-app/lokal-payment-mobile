package com.lokalapps.sdk.payment.razorpay.host

import com.lokalapps.sdk.payment.host.LokalGatewayHostContributor
import com.lokalapps.sdk.core.buildtools.HostContribution
import com.lokalapps.sdk.core.buildtools.VendorPackage
import org.gradle.api.Project
import org.gradle.api.artifacts.Dependency

/**
 * Razorpay Checkout's iOS requirement: the `razorpay-pod` SPM package at the exact version
 * `:razorpay-checkout` compiled its cinterop against (`VENDOR_SDK_VERSION`, generated from the
 * catalog), so the host links the same binary the bindings were built for. The bindings bind to
 * the package's module interface only (see the gateway's build script), so all the host needs
 * is the vendor package linked at the app target.
 */
class RazorpayHostContributor : LokalGatewayHostContributor {

    override val module = OWNED_MODULE

    override fun contribute(target: Project, dependency: Dependency): List<HostContribution> =
        listOf(
            VendorPackage(
                url = "https://github.com/razorpay/razorpay-pod",
                exactVersion = VENDOR_SDK_VERSION,
                packageName = "razorpay-pod",
                productName = "RazorpayCheckout",
            ),
        )
}
