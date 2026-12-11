package com.lokalapps.sdk.payment.shared

import com.lokalapps.sdk.payment.host.LokalPaymentSdkExtension
import com.lokalapps.sdk.payment.host.PAYMENT_EXTENSION_NAME
import com.lokalapps.sdk.core.buildtools.LokalSdkHostAdapter
import com.lokalapps.sdk.core.buildtools.LokalSdkHostExtension
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.plugins.ExtensionAware
import java.util.Properties

/**
 * Payment's hook into Core's host plugin (`com.lokalapps.sdk.core.host`), found by ServiceLoader
 * whenever a host applies that plugin to a module. The host's shared KMP module — the one that
 * declares `XCFramework("<name>")` and whose `commonMain` consumes the gateways — is where it does
 * its work. It owns exactly what is Payment's to decide:
 *
 * 1. **Gateway selection.** The host lists what it ships as
 *    `lokalSdkHost { payment { gateways = listOf(JUSPAY, …) } }`; the `payment { }` block is nested
 *    into Core's extension here, so it exists only for a host that named Payment in its settings.
 *    The selection becomes Maven coordinates at this plugin's own version (`:shared` always, one
 *    per gateway), so gateway versions equal the plugin's by construction and a host never writes
 *    an SDK coordinate.
 * 2. **Gateway contributions.** For each selected gateway with a
 *    [com.lokalapps.sdk.payment.host.LokalGatewayHostContributor], its vendor package / Swift
 *    sources / plist entries / pre-build step / bundled resources, plus the baseline UPI query
 *    schemes every host needs.
 *
 * Everything else — the generated `Package.swift`, XCFramework staging, the Xcode project, plist and
 * scheme patches, the pre-build dispatcher — is Core's, shared with every other Lokal SDK in the app
 * and configured once by the host through `lokalSdkHost { ios { … } }`.
 */
class PaymentHostAdapter : LokalSdkHostAdapter {

    override fun attach(project: Project, host: LokalSdkHostExtension) {
        val config = (host as ExtensionAware).extensions.create(PAYMENT_EXTENSION_NAME, LokalPaymentSdkExtension::class.java)
        val versions = versions()
        val contributions = PaymentHostContributions(
            project = project,
            config = config,
            sdkVersion = versions.getProperty("version"),
            coreVersion = versions.getProperty("coreVersion"),
        )
        host.register(CONTRIBUTOR_ID) {
            // Gateway contributors do real work (unpack an iossrc jar, write MerchantConfig.json),
            // so they run only for Apple hosts. Core collects the definitive requirement set in its
            // own afterEvaluate, when the host's targets are final; an earlier call from a dependency
            // provider sees the targets declared so far.
            contributions.contribute(includeIos = hasApple)
        }

        project.afterEvaluate { failIfGatewaysDeclaredByHand(project, config) }
    }

    /**
     * Fails a host that declares gateway coordinates by hand instead of selecting them
     * through [LokalPaymentSdkExtension.gateways], which is the only supported path.
     *
     * Checked only when the selection is *empty*, which is the case that matters: without this the build succeeds and the failure surfaces at runtime as
     * "no handler registered" for a gateway the developer can plainly see in their build file.
     * An empty selection also means Payment has contributed nothing but `:shared` (filtered
     * below), so the scan cannot mistake our own additions for the host's.
     */
    private fun failIfGatewaysDeclaredByHand(project: Project, config: LokalPaymentSdkExtension) {
        if (config.gateways.isNotEmpty()) return
        val declared = project.configurations.asSequence()
            .flatMap { it.dependencies.asSequence() }
            .filter { it.group == PaymentHostContributions.SDK_GROUP && it.name != PaymentHostContributions.SHARED_ARTIFACT }
            .map { it.name }
            .distinct()
            .sorted()
            .toList()
        if (declared.isEmpty()) return
        throw GradleException(
            "Gateway modules are selected through 'lokalSdkHost { payment { gateways = listOf(…) } }', " +
                "not declared as dependencies. Remove these from ${project.path}'s " +
                "dependencies and list them in the extension instead: " +
                declared.joinToString(", ") { "com.lokalapps.sdk.payment:$it" },
        )
    }

    private fun versions(): Properties = Properties().apply {
        checkNotNull(PaymentHostAdapter::class.java.getResourceAsStream("/payment-sdk-version.properties")) {
            "payment-sdk-version.properties is missing from the Payment plugin jar"
        }.use { load(it) }
    }

    private companion object {
        /** Qualifies every Payment module in Core's requirement set: `payment/shared`, `payment/juspay`, … */
        const val CONTRIBUTOR_ID = "payment"
    }
}
