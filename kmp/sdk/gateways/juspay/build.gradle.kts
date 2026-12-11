import com.lokalapps.sdk.payment.buildsrc.registerModuleVersionTask
import com.lokalapps.sdk.payment.buildsrc.registerVendorVersionTask
import com.lokalapps.sdk.core.buildtools.producer.FetchXcFramework
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.kotlin.serialization)
    `maven-publish`
}

group = "com.lokalapps.sdk.payment"

lokalSdk {
    skipIosTestBinaries(
        "iosMain binds to the vendored HyperSDK.xcframework (+ HyperCore, Airborne). The " +
            "framework search path is passed to cinterop only, so linking a test executable " +
            "fails with \"Undefined symbols: _OBJC_CLASS_\$_HyperServices\". The commonTest " +
            "suite still runs on the Android host.",
    )
}

// Single source for the iOS HyperSDK version — drives the
// fetchHyperSdkXcFramework task below (the xcframework the cinterops compile against)
// and generateIosVendorVersion, and (via the same catalog entry) the juspay
// host-contributor's `.package(url:, exact:)` pin, so none can drift.
val iosVendorSdkVersion = libs.versions.juspay.spm.ios.get()

// Bakes this module's own version (root gradle.properties) into commonMain,
// same pattern as :shared's generatePaymentSdkVersion — so GatewayMetadata's
// moduleVersion can never drift from the published artifact version.
val generateModuleVersion = registerModuleVersionTask(
    taskName = "generateModuleVersion",
    packageName = "com.lokalapps.sdk.payment.juspay",
)

// Bakes gradle/libs.versions.toml's juspay-hypersdk entry into androidMain as
// GatewayMetadata's Android vendorSdkVersion — the same version this module
// compiles Android against (and JuspayHostAndroidContributor.DEFAULT_SDK_VERSION pins the
// host's runtime HyperSDK to), so it can't drift.
val generateAndroidVendorVersion = registerVendorVersionTask(
    taskName = "generateAndroidVendorVersion",
    packageName = "com.lokalapps.sdk.payment.juspay",
    vendorSdkVersion = libs.versions.juspay.hypersdk.get(),
)

// Bakes this build script's iosVendorSdkVersion (the HyperSDK version
// above) into iosMain as GatewayMetadata's iOS vendorSdkVersion.
val generateIosVendorVersion = registerVendorVersionTask(
    taskName = "generateIosVendorVersion",
    packageName = "com.lokalapps.sdk.payment.juspay",
    vendorSdkVersion = iosVendorSdkVersion,
)

// HyperCore and Airborne are HyperSDK's transitive iOS dependencies — HyperSDK.framework's
// headers `#import <HyperCore/…>` and `@import Airborne`, so all three xcframeworks must be
// on the cinterop framework search path. These versions are exactly what hypersdk-ios
// $iosVendorSdkVersion's Package.swift pins; kept here rather than in the catalog because
// only this SDK-side cinterop needs them — the CONSUMER resolves the whole graph
// automatically through the single hypersdk-ios SPM package (juspay host-contributor).
val hyperCoreVersion = "1.0.4"
val airborneVersion = "0.37.0"

// Fetches HyperSDK.xcframework (+ HyperCore, Airborne) straight from Juspay's public release
// CDN — the same zips github.com/juspay/hypersdk-ios's binary targets point at — so the
// cinterops below have real headers/module maps to compile against. The merchant-asset
// pipeline is a consumer-side concern (juspay host-contributor). These archives are used only by the SDK producer build to compile
// the published Kotlin/Native bindings; they are not embedded in the gateway klib. The
// host independently resolves the pinned hypersdk-ios package through SwiftPM. Cacheable
// via version input tracking. Requires network at producer-build time.
// One Core FetchXcFramework task per archive, landing as vendorXcFrameworks/<Name>.xcframework.
// No checksum pin: these archives only feed cinterop (nothing from them ships in the klib) and
// the host's SwiftPM verifies the HyperSDK binary it actually links. The task logs each
// archive's SHA-256 so a build log still records what the bindings were compiled against.
fun fetchJuspayXcFramework(name: String, version: String, cdnPath: String) =
    tasks.register("fetch${name}XcFramework", FetchXcFramework::class.java) {
        vendorVersion.set(version)
        frameworkName.set("$name.xcframework")
        downloadUrl.set("https://public.releases.juspay.in/release/ios/$cdnPath/$version/$name.zip")
        outputDirectory.set(layout.buildDirectory.dir("vendorXcFrameworks/$name.xcframework"))
    }
val fetchHyperSdk = fetchJuspayXcFramework("HyperSDK", iosVendorSdkVersion, "hyper-sdk")
val fetchHyperCore = fetchJuspayXcFramework("HyperCore", hyperCoreVersion, "hyper-core")
val fetchAirborne = fetchJuspayXcFramework("Airborne", airborneVersion, "airborne")
val fetchHyperSdkXcFramework = tasks.register("fetchHyperSdkXcFramework") {
    dependsOn(fetchHyperSdk, fetchHyperCore, fetchAirborne)
}
val vendorXcFrameworksDir = fetchHyperSdkXcFramework.map {
    layout.buildDirectory.dir("vendorXcFrameworks").get()
}
// cinterops are configured below with plain compilerOpts strings, so Gradle can't infer this
// dependency on its own — same wiring as razorpay-checkout's fetch task.
tasks.matching { it.name.startsWith("cinteropHyperSDK") }.configureEach {
    // Same reasoning as razorpay-checkout's cinterop inputs: dependsOn orders, these invalidate.
    // All three versions, since all three frameworks are on the -F path and any of their headers
    // can change what the bindings resolve to.
    inputs.property("hypersdk", iosVendorSdkVersion)
    inputs.property("hypercore", hyperCoreVersion)
    inputs.property("airborne", airborneVersion)
    dependsOn(fetchHyperSdkXcFramework)
}

val publishedKotlinBaseline = KotlinVersion.fromVersion(
    libs.versions.published.kotlin.baseline.get().substringBeforeLast('.'),
)

kotlin {
    compilerOptions {
        languageVersion.set(publishedKotlinBaseline)
        apiVersion.set(publishedKotlinBaseline)
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }

    android {
        namespace = "com.lokalapps.sdk.payment.juspay"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()

        optimization {
            consumerKeepRules.apply {
                publish = true
                file("consumer-rules.pro")
            }
        }

        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_11)
        }

        withHostTest {}
    }

    // Direct Kotlin/Native cinterops against the fetched HyperSDK.xcframework. HyperSDK.def's
    // `package = vendor.HyperSDK` is where the generated bindings land, so iosMain imports
    // `import vendor.HyperSDK.HyperServices`.
    // No `framework {}` block: only the CONSUMER
    // assembles an XCFramework; this module just compiles and ships as a plain klib on Maven.
    // All three vendor frameworks go on the -F path per slice: HyperSDK's module can't be
    // resolved without HyperCore (imported by its headers) and Airborne (@import'd by its
    // Swift header) alongside it. Device targets use the ios-arm64 slice; simulator targets
    // the ios-arm64_x86_64-simulator slice.
    fun org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget.hyperSdkCinterop(slice: String) {
        compilations.getByName("main").cinterops.create("HyperSDK") {
            defFile(project.file("src/nativeInterop/cinterop/HyperSDK.def"))
            val base = vendorXcFrameworksDir.get().asFile
            compilerOpts(
                "-fmodules",
                "-F${base}/HyperSDK.xcframework/$slice",
                "-F${base}/HyperCore.xcframework/$slice",
                "-F${base}/Airborne.xcframework/$slice",
            )
        }
    }
    iosArm64 { hyperSdkCinterop("ios-arm64") }
    iosSimulatorArm64 { hyperSdkCinterop("ios-arm64_x86_64-simulator") }

    sourceSets {
        commonTest.dependencies { implementation(project(":test-kit")) }
        commonMain {
            kotlin.srcDir(generateModuleVersion)
            dependencies {
                api(project(":shared"))
                implementation(kotlin("stdlib", libs.versions.published.kotlin.baseline.get()))
                implementation(libs.kotlinx.coroutines.core)
                implementation(libs.kotlinx.serialization.json)
            }
        }
        androidMain {
            kotlin.srcDir(generateAndroidVendorVersion)
            dependencies {
                // compileOnly: host applies the hypersdk plugin which supplies
                // these at runtime; consumers who don't use Juspay must not get them
                // on their classpath. Real, public artifacts.
                compileOnly(libs.juspay.hypersdk)
                compileOnly(libs.juspay.hyperinteg)
                implementation(libs.androidx.fragment)
            }
        }
        iosMain {
            kotlin.srcDir(generateIosVendorVersion)
        }
    }
}
