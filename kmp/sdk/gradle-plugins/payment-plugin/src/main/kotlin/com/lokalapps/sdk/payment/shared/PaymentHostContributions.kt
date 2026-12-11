package com.lokalapps.sdk.payment.shared

import com.lokalapps.sdk.payment.host.LokalGatewayHostContributor
import com.lokalapps.sdk.payment.host.LokalPaymentSdkExtension
import com.lokalapps.sdk.core.buildtools.CommonMainDependency
import com.lokalapps.sdk.core.buildtools.DependencyVisibility
import com.lokalapps.sdk.core.buildtools.HostContribution
import com.lokalapps.sdk.core.buildtools.InfoPlistEntries
import com.lokalapps.sdk.core.buildtools.ModuleContribution
import org.gradle.api.GradleException
import org.gradle.api.Project
import java.util.ServiceLoader

/**
 * Turns the host's `lokalSdkHost { payment { gateways = … } }` selection into Core's requirement
 * vocabulary: one [ModuleContribution] for `:shared` and one per selected gateway.
 *
 * Dependencies are `commonMainApi` and exported to Apple: Core's host builds one umbrella
 * framework for every Lokal SDK and exports exactly what each SDK declares, so a Swift caller
 * (the React Native bridge, a SwiftUI host) sees `LokalPaymentSdk`, the models and each selected
 * gateway's façade from that one framework. Core's runtime is declared and exported with
 * `:shared` as well: the Kotlin dependency would arrive transitively through every Payment
 * module's `api` on it, but an Apple export never is, and a Swift host installs its logger
 * through Core's `Log`.
 */
internal class PaymentHostContributions(
    private val project: Project,
    private val config: LokalPaymentSdkExtension,
    private val sdkVersion: String,
    private val coreVersion: String,
) {
    private val contributors: Map<String, LokalGatewayHostContributor> by lazy {
        val byModule = ServiceLoader.load(
            LokalGatewayHostContributor::class.java,
            PaymentHostAdapter::class.java.classLoader,
        ).toList().groupBy { it.module }
        val duplicates = byModule.filterValues { it.size > 1 }.keys.sorted()
        if (duplicates.isNotEmpty()) {
            throw GradleException("Multiple Lokal gateway host contributors registered for: " + duplicates.joinToString())
        }
        byModule.mapValues { (_, matches) -> matches.single() }
    }

    /**
     * [includeIos] is false when the host has no Apple targets: then only the dependency list is
     * returned, and no gateway contributor runs. Gateway contributors write files and resolve
     * artifacts, which is work for an iOS host only.
     */
    fun contribute(includeIos: Boolean): List<ModuleContribution> {
        val shared = ModuleContribution(
            id = "$CONTRIBUTOR_ID/$SHARED_ARTIFACT",
            contributions = buildList {
                add(dependency(SHARED_ARTIFACT))
                add(
                    CommonMainDependency(
                        coordinates = "$CORE_GROUP:$CORE_RUNTIME_ARTIFACT:$coreVersion",
                        visibility = DependencyVisibility.API,
                        exportToApple = true,
                    ),
                )
                // UPI app detection is a :shared concern available to every host regardless of
                // gateway, so its query schemes ride with :shared, not with :upi-intent.
                if (includeIos) add(InfoPlistEntries(queriesSchemes = BASELINE_UPI_QUERY_SCHEMES))
            },
        )
        val gateways = config.gateways.distinct().map { gateway ->
            val dependency = dependency(gateway.artifactId)
            ModuleContribution(
                id = "$CONTRIBUTOR_ID/${gateway.artifactId}",
                contributions = buildList<HostContribution> {
                    add(dependency)
                    if (includeIos) {
                        // Each contributor is handed the same Dependency this plugin adds to
                        // commonMain — native-iap reads group/name/version off it to build its
                        // `:iossrc@jar` coordinate, so it stays a real Dependency rather than a
                        // hand-assembled string.
                        val created = project.dependencies.create(dependency.coordinates)
                        addAll(contributors[gateway.artifactId]?.contribute(project, created).orEmpty())
                    }
                },
            )
        }
        return listOf(shared) + gateways
    }

    private fun dependency(artifactId: String) = CommonMainDependency(
        coordinates = "$SDK_GROUP:$artifactId:$sdkVersion",
        visibility = DependencyVisibility.API,
        exportToApple = true,
    )

    companion object {
        /** The Maven group shared by every Lokal Payment SDK module. */
        const val SDK_GROUP = "com.lokalapps.sdk.payment"

        /** The core runtime module, added for every host regardless of gateway selection. */
        const val SHARED_ARTIFACT = "shared"

        /** Core's bundle coordinate; Core's host plugin expands it into the individual runtime artifacts. */
        const val CORE_GROUP = "com.lokalapps.sdk.core"
        const val CORE_RUNTIME_ARTIFACT = "core-runtime"

        private const val CONTRIBUTOR_ID = "payment"

        /**
         * The UPI apps the SDK checks for with `canOpenURL` before offering a UPI-intent
         * redirect — every host gets these regardless of gateway (UPI detection is a `:shared`
         * concern).
         */
        val BASELINE_UPI_QUERY_SCHEMES = listOf(
            "credpay", "phonepe", "paytmmp", "tez", "bhim", "myairtel", "slice-upi",
            "ppe", "amazonpay", "kiwi", "navipay", "mobikwik", "popclubapp", "super",
            "postpe", "jupiter", "hdfcbanknb", "aunb", "imobileappnb", "simplypayupi",
            "tnupi", "magnetapp", "lxme", "indmoney", "whatsapp", "canaraaipe", "fpupi",
            "scapia", "salaryse", "bajajpayupi", "curieapp", "aufmobile", "devtools",
            "cugext",
        )
    }
}
