package com.lokalapps.sdk.payment.juspay.host

import com.lokalapps.sdk.payment.host.LokalGatewayHostContributor
import com.lokalapps.sdk.core.buildtools.BundledResource
import com.lokalapps.sdk.core.buildtools.HostContribution
import com.lokalapps.sdk.core.buildtools.LokalSdkHostExtension
import com.lokalapps.sdk.core.buildtools.PrebuildStep
import com.lokalapps.sdk.core.buildtools.VendorPackage
import com.lokalapps.sdk.core.buildtools.resolveIosAppDirectory
import org.gradle.api.Project
import org.gradle.api.artifacts.Dependency
import java.io.File

/**
 * Juspay's build-time contribution to an iOS host's build. `PaymentHostAdapter`, in the
 * `com.lokalapps.sdk.payment.settings` plugin's jar, finds it via ServiceLoader and calls it
 * only when the host selects [module] (`juspay`) — this jar is always on the settings
 * classpath, so "not used" is "never called", not absence.
 *
 * Three responsibilities:
 *
 *  1. **Link HyperSDK** — contributes the `juspay/hypersdk-ios` SPM package (product
 *     `HyperSDK`). That one package transitively pulls HyperCore, JuspaySafeBrowser and
 *     Airborne on the consumer side, so — unlike the SDK-side cinterop, which fetches all
 *     three xcframeworks by hand (see :juspay build.gradle.kts) — nothing else is declared
 *     here. `packageName` is the URL slug `hypersdk-ios`, NOT the `HyperSDK` product name
 *     (SPM resolves `.product(name:, package:)` by URL-derived identity — see
 *     [VendorPackage]).
 *
 *  2. **Emit `MerchantConfig.json` + `LokalJuspayConfig.json`** ([writeMerchantConfig],
 *     [writeLokalJuspayConfig]) — both from the same `juspayClientId` gradle property
 *     `JuspayHostAndroidContributor` forwards, so a host declares its Juspay clientId exactly once.
 *     `MerchantConfig.json` feeds HyperSDK's
 *     asset pipeline, which needs to know which merchant's assets to download.
 *     `LokalJuspayConfig.json` is a small SDK-owned file whose schema this SDK fully controls;
 *     `IOSJuspayClient` (in `:juspay`) reads it at runtime to resolve HyperServices' required
 *     `clientId` itself — kept separate from `MerchantConfig.json` so that runtime read never
 *     couples to HyperSDK's `clientConfigs` shape (Juspay's contract, not ours). No host code
 *     ever passes a clientId anywhere, matching how Android already resolves it entirely
 *     internally via `hypersdk.plugin`.
 *
 *  3. **Contribute the `Fuse.rb` pre-build step** ([PrebuildStep]) —
 *     HyperSDK's merchant-asset download (its "Validate Mandatory Files" build phase fails
 *     without it) needs Xcode's build environment to locate the unpacked HyperSDK binary
 *     artifact under DerivedData, so it can't run at Gradle-sync time. It runs from the pre-build
 *     script Core's host plugin generates, which a single scheme pre-build action calls (see
 *     [PrebuildStep]). Running `Fuse.rb` is also what writes Juspay's URL/query schemes into
 *     `Info.plist` — it patches the plist itself, via the `xcodeproj` gem — so this
 *     contributor patches no plist itself. The step then runs `ValidateHyperSDK.rb`, which
 *     only validates; see [FUSE_PREBUILD_SCRIPT] for why that one is best-effort.
 *
 * What this deliberately does NOT do:
 *  - **Edit the Xcode project** — Core's host plugin does. When the host sets
 *    `lokalSdkHost { ios { xcodeProject = … } }`, each Gradle sync adds the Swift package, both
 *    config files and the scheme pre-build action to the project. A host whose project
 *    XcodeGen or Tuist generates leaves `xcodeProject` unset and declares the three in its own
 *    spec (see docs/integrating-the-sdk.md, "4. iOS", "A project that XcodeGen or Tuist
 *    generates"). Either way every gateway's step (including this one) runs through that one
 *    pre-build action.
 *  - **Add a cinterop** — the Kotlin bindings already ride in via the published :juspay klib
 *    (Maven), compiled against the direct HyperSDK.xcframework cinterop.
 */
class JuspayHostContributor : LokalGatewayHostContributor {

    override val module = OWNED_MODULE

    override fun contribute(target: Project, dependency: Dependency): List<HostContribution> {
        // Resolve once and fail loudly here (a host that imports :juspay intends to use it),
        // as `hypersdk.plugin` does on Android — then feed both generated files from the
        // single value.
        val clientId = target.providers.gradleProperty(CLIENT_ID_PROPERTY).orNull
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        checkNotNull(clientId) {
            "Host imports :juspay but has not set the '$CLIENT_ID_PROPERTY' gradle property " +
                "(gradle.properties, or -P/ORG_GRADLE_PROJECT_…) — required to generate " +
                "MerchantConfig.json for HyperSDK's merchant asset download and " +
                "LokalJuspayConfig.json for the SDK's runtime clientId resolution. " +
                "Remove '$OWNED_MODULE' from the selected gateways if you don't use Juspay. " +
                "Expo apps should set 'juspay.clientId' in the Lokal Payment plugin " +
                "configuration in app.json/app.config.js."
        }
        val iosAppDir = resolveIosAppDirectory(target, target.extensions.getByType(LokalSdkHostExtension::class.java).ios)
        val merchantConfig = writeMerchantConfig(iosAppDir, clientId)
        val lokalJuspayConfig = writeLokalJuspayConfig(iosAppDir, clientId)

        return listOf(
            // Both files are useless unless they end up INSIDE the built .app: HyperSDK's asset
            // pipeline reads MerchantConfig.json, and IOSJuspayClient.resolveClientId reads
            // LokalJuspayConfig.json via NSBundle.pathForResource — which returns nil (and throws)
            // when the file isn't an app-target member. Declaring them here makes Core's host
            // plugin wire both into the host's Resources build phase.
            BundledResource(merchantConfig.absolutePath),
            BundledResource(lokalJuspayConfig.absolutePath),
            VendorPackage(
                url = "https://github.com/juspay/hypersdk-ios",
                exactVersion = VENDOR_SDK_VERSION,
                packageName = "hypersdk-ios",
                productName = "HyperSDK",
            ),
            PrebuildStep(name = "juspay", script = FUSE_PREBUILD_SCRIPT),
        )
    }

    /**
     * Writes `MerchantConfig.json` in HyperSDK's SPM shape
     * (`{ "clientConfigs": { "<client-id>": {} } }`) into [iosAppDir] — the app directory beside
     * the `.xcodeproj`, where HyperSDK's `Fuse.rb`/`ValidateHyperSDK.rb` pre-build action reads
     * it (see [resolveIosAppDirectory]).
     * Runtime clientId resolution does not read this file — see [writeLokalJuspayConfig].
     * Written whenever Core's host plugin collects this gateway's contributions, so it's
     * current on every Gradle sync.
     */
    private fun writeMerchantConfig(iosAppDir: File, clientId: String): File =
        File(iosAppDir, "MerchantConfig.json").apply {
            writeText(
                """
                {
                  "clientConfigs": {
                    "$clientId": {}
                  }
                }
                """.trimIndent() + "\n",
            )
        }

    /**
     * Writes `LokalJuspayConfig.json` (`{ "clientId": "<client-id>" }`) into [iosAppDir], beside
     * the `.xcodeproj` — a small SDK-owned file whose schema this SDK fully controls, read by
     * `IOSJuspayClient` (in `:juspay`) at runtime to resolve HyperServices' required clientId.
     * Deliberately separate from HyperSDK's own [writeMerchantConfig] output: that file's
     * `clientConfigs` shape is Juspay's contract, so reading it at runtime would couple us to a
     * schema we don't own. Like `MerchantConfig.json` it must be an app-target member — both are
     * returned as a [BundledResource], so Core's host plugin wires them into hosts that set
     * `lokalSdkHost { ios { xcodeProject = … } }`. A host whose project XcodeGen or Tuist
     * generates declares them in its own spec (see docs/integrating-the-sdk.md, "A project that
     * XcodeGen or Tuist generates").
     */
    private fun writeLokalJuspayConfig(iosAppDir: File, clientId: String): File =
        File(iosAppDir, "LokalJuspayConfig.json").apply {
            writeText(
                """
                {
                  "clientId": "$clientId"
                }
                """.trimIndent() + "\n",
            )
        }

    private companion object {
        /**
         * `/bin/sh` snippet run by the pre-build script Core's host plugin generates, before each Xcode
         * build, mirroring the pre-action in HyperSDK's own SPM integration guide.
         *
         * `Fuse.rb` ships INSIDE HyperSDK's binary artifact (`HyperSDK.zip`), which Xcode unpacks
         * into `SourcePackages/artifacts/<package>/<target>/` while resolving the package graph.
         * It is NOT in the `hypersdk-ios` source checkout — that repo is a pure dependency
         * aggregator (a `Package.swift` declaring `.binaryTarget`s, and nothing else). Since
         * `Fuse.rb` finds `HyperSDK.xcframework` relative to its own path and unpacks the merchant
         * assets into it, it has to run where it sits; it can't be copied elsewhere.
         *
         * Three things this gets right that are easy to get wrong:
         *  - **cwd** — `Fuse.rb` reads `./MerchantConfig.json` relative to the working directory,
         *    and locates the `.xcodeproj` there to patch `Info.plist` with Juspay's URL/query
         *    schemes. Run from anywhere else it silently downloads nothing, so this `cd`s to
         *    `$PROJECT_DIR` first.
         *  - **when it runs** — `Fuse.rb` fetches its real implementation (`FuseRemote.rb`) over
         *    the network on every invocation, so running it unconditionally would put the network
         *    on the critical path of every incremental compile. Gated on a marker (plus Xcode's
         *    `clean`), exactly like HyperSDK's documented pre-action. The marker lives inside the
         *    artifact, so a re-extracted artifact — fresh DerivedData, bumped version — re-fuses
         *    by itself with no staleness bookkeeping on our side.
         *  - **what actually validates** — `Fuse.rb` exits 0 even when the asset download fails
         *    (it only prints), so it is not a reliable gate. `ValidateHyperSDK.rb` is, but
         *    `Fuse.rb` downloads it best-effort and merely warns if that fails — so a missing
         *    validator leaves the marker untouched to retry next build rather than hard-failing
         *    the build on a transient fetch of a script we don't own.
         */
        val FUSE_PREBUILD_SCRIPT = """
            set -eu
            if [ -z "${'$'}{BUILD_DIR:-}" ] || [ -z "${'$'}{PROJECT_DIR:-}" ]; then
              echo "error: Lokal Payment SDK: BUILD_DIR/PROJECT_DIR are not set. Set this scheme" >&2
              echo "       pre-build action's 'Provide build settings from' to your app target." >&2
              exit 1
            fi

            # Xcode unpacks HyperSDK.zip (which carries Fuse.rb) under SourcePackages/artifacts.
            sp_dir="${'$'}{BUILD_DIR%Build/*}SourcePackages"
            pkg_dir="${'$'}sp_dir/artifacts/hypersdk-ios/HyperSDK"
            if [ ! -f "${'$'}pkg_dir/Fuse.rb" ] && [ -d "${'$'}sp_dir/artifacts" ]; then
              # Artifact layout is Xcode's, not a published contract — fall back to a search.
              found=${'$'}(find "${'$'}sp_dir/artifacts" -name Fuse.rb -path '*hypersdk*' 2>/dev/null | head -n 1)
              [ -n "${'$'}found" ] && pkg_dir=${'$'}(dirname -- "${'$'}found")
            fi
            if [ ! -f "${'$'}pkg_dir/Fuse.rb" ]; then
              echo "error: Lokal Payment SDK could not find HyperSDK's Fuse.rb under" >&2
              echo "       ${'$'}sp_dir/artifacts. Xcode downloads HyperSDK's binary artifact while" >&2
              echo "       resolving the package graph, so this almost always means resolution did" >&2
              echo "       not complete. Check the 'Resolving package dependencies' step in the" >&2
              echo "       build log, and that the host XCFramework the generated Package.swift" >&2
              echo "       points at has been assembled. See" >&2
              echo "       https://github.com/lokal-app/lokal-payment-mobile/blob/main/kmp/sdk/docs/integrating-the-sdk.md" >&2
              exit 1
            fi

            # Fuse reads ./MerchantConfig.json and finds the .xcodeproj relative to the cwd.
            cd "${'$'}PROJECT_DIR"

            marker="${'$'}pkg_dir/HyperSDK.xcframework/.lokal_fuse_completed"
            if [ ! -f "${'$'}marker" ] || [ "${'$'}{ACTION:-}" = "clean" ]; then
              echo "Lokal Payment SDK: downloading Juspay HyperSDK merchant assets"
              ruby "${'$'}pkg_dir/Fuse.rb"
            fi

            if [ -f "${'$'}pkg_dir/ValidateHyperSDK.rb" ]; then
              ruby "${'$'}pkg_dir/ValidateHyperSDK.rb"
              touch "${'$'}marker"
            else
              echo "warning: Lokal Payment SDK: HyperSDK did not provide ValidateHyperSDK.rb;" >&2
              echo "         retrying the Juspay asset download on the next build." >&2
            fi
        """.trimIndent()

        // Same gradle property JuspayHostAndroidContributor reads — one host-declared value
        // shared across both platforms.
        const val CLIENT_ID_PROPERTY = "juspayClientId"
    }
}
