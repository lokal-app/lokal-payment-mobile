package com.lokalapps.sdk.payment.host

import com.lokalapps.sdk.core.buildtools.HostContribution
import org.gradle.api.Project
import org.gradle.api.artifacts.Dependency

/**
 * A gateway's build-time contributions to the host's generated local Swift package, in Core's
 * [HostContribution] vocabulary (vendor packages, Swift source targets, Info.plist entries,
 * pre-build steps, bundled resources). It *returns* contributions instead of performing file
 * IO: Core's host plugin owns the single generated `Package.swift` and aggregates every SDK's
 * contributions into it, so contributors can't each independently patch the same manifest.
 *
 * Each gateway that must link a vendor SPM package into the host's iOS build ships one
 * implementation and registers it in
 * `META-INF/services/com.lokalapps.sdk.payment.host.LokalGatewayHostContributor`. Discovered
 * by `PaymentHostAdapter`, the `com.lokalapps.sdk.payment.settings` jar's hook into Core's host
 * plugin, via [java.util.ServiceLoader].
 *
 * Gating is the adapter's job, not the contributor's: it calls [contribute] only for
 * modules selected through `lokalSdkHost { payment { gateways = … } }`, and only when the host has Apple
 * targets, passing the corresponding [Dependency]. Every contributor jar is always on the settings
 * classpath, so a gateway the host did not select is simply never called. Host-wide iOS settings
 * (the Xcode project, the Info.plist) are read from Core's `lokalSdkHost` extension on [Project].
 */
interface LokalGatewayHostContributor {
    /** The SDK module (group `com.lokalapps.sdk.payment`) this gateway owns, e.g. `"juspay"`. */
    val module: String

    /**
     * The [HostContribution]s this gateway needs from the host's iOS build — any combination
     * of kinds, in any number. Returns an empty list to contribute nothing, which covers the
     * present-but-inapplicable case (e.g. a required artifact isn't published); there is
     * deliberately no second, nullable way to say the same thing.
     */
    fun contribute(target: Project, dependency: Dependency): List<HostContribution>
}
