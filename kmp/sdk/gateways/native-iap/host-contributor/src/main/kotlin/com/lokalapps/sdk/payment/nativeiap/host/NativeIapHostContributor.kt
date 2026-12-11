package com.lokalapps.sdk.payment.nativeiap.host

import com.lokalapps.sdk.payment.host.LokalGatewayHostContributor
import com.lokalapps.sdk.core.buildtools.HostContribution
import com.lokalapps.sdk.core.buildtools.SourceTarget
import org.gradle.api.Project
import org.gradle.api.artifacts.Dependency

/**
 * Native IAP's iOS requirement: its StoreKit bridge is first-party Swift, published as the
 * gateway's `iossrc` Maven artifact and compiled into the host's generated Swift package as a
 * source target (there is no vendor package and no prebuilt binary). This contributor unpacks
 * that artifact into the host's build directory and points Core's [SourceTarget] at it; all the
 * host needs is the Swift source compiled and linked at the app target.
 */
class NativeIapHostContributor : LokalGatewayHostContributor {

    override val module = OWNED_MODULE

    override fun contribute(target: Project, dependency: Dependency): List<HostContribution> {
        // The Payment plugin only calls us when the host selects :native-iap, but building the
        // iossrc artifact coordinate needs a version — a versionless declaration can't be
        // fetched, so bail (present-but-inapplicable). group/name/version come straight off the
        // dependency the plugin handed us, so nothing is hand-repeated here.
        val version = dependency.version ?: return emptyList()

        // `@jar` = artifact-only (skip the KMP variant/metadata + klib graph); the lenient
        // view yields nothing if the iossrc classifier isn't published.
        val iossrc = target.configurations.detachedConfiguration(
            target.dependencies.create(
                "${dependency.group}:${dependency.name}:$version:iossrc@jar",
            ),
        ).apply { isTransitive = false }
            .incoming.artifactView { it.isLenient = true }.files
        val jar = iossrc.files.firstOrNull() ?: return emptyList()

        val outDir = target.layout.buildDirectory
            .dir("lokal/spmSources/$OWNED_MODULE").get().asFile
        outDir.deleteRecursively()
        target.copy { copy ->
            copy.from(target.zipTree(jar)) { spec ->
                spec.include("*.swift")
                spec.exclude("META-INF/**")
            }
            copy.into(outDir)
        }

        return listOf(
            SourceTarget(
                name = BRIDGE_TARGET,
                sourceDir = outDir.absolutePath,
                linkedFrameworks = listOf("StoreKit"),
            ),
        )
    }

    private companion object {
        const val BRIDGE_TARGET = "NativeIapBridge"
    }
}
