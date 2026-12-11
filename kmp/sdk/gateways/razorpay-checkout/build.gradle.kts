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
        "iosMain binds to the vendored Razorpay.xcframework. The framework search " +
            "path is passed to cinterop only, so linking a test executable fails with " +
            "\"Could not find or use auto-linked framework 'Razorpay'\".",
    )
}

// Single source for the iOS Razorpay SDK version — feeds fetchRazorpayXcFramework
// (the xcframework the cinterops compile against) and generateIosVendorVersion below,
// and (via the same catalog entry) the razorpay host-contributor's
// `.package(url:, exact:)` pin, so none can drift.
val iosVendorSdkVersion = libs.versions.razorpay.spm.ios.get()

// Bakes this module's own version (root gradle.properties) into commonMain,
// same pattern as :shared's generatePaymentSdkVersion — so GatewayMetadata's
// moduleVersion can never drift from the published artifact version.
// Generated into this module's own package (its Android namespace), not the
// com.lokalapps.sdk.payment.razorpay package it shares with :razorpay-customui: a host
// framework exports both klibs, and Kotlin/Native's linker rejects two internal top-level
// declarations with the same package and name across exported libraries.
val generateModuleVersion = registerModuleVersionTask(
    taskName = "generateModuleVersion",
    packageName = "com.lokalapps.sdk.payment.checkout",
)

// Bakes gradle/libs.versions.toml's razorpay-checkout entry into androidMain
// as GatewayMetadata's Android vendorSdkVersion — the same version this
// module compiles Android against, so it can't drift.
val generateAndroidVendorVersion = registerVendorVersionTask(
    taskName = "generateAndroidVendorVersion",
    packageName = "com.lokalapps.sdk.payment.checkout",
    vendorSdkVersion = libs.versions.razorpay.checkout.get(),
)

// Bakes this build script's iosVendorSdkVersion (the razorpay-pod version
// above) into iosMain as GatewayMetadata's iOS vendorSdkVersion.
val generateIosVendorVersion = registerVendorVersionTask(
    taskName = "generateIosVendorVersion",
    packageName = "com.lokalapps.sdk.payment.checkout",
    vendorSdkVersion = iosVendorSdkVersion,
)

// Fetches razorpay-pod's vendored Pod directory straight from its GitHub tag
// so the cinterops below have RazorpayStandard + RazorpayCore headers/module maps to compile
// against.
// Core's FetchXcFramework: GitHub's zip of the tag, with the `Pod` directory of the versioned
// root extracted as vendorXcFrameworks/RazorpayPod. This archive is used only by the SDK producer
// build to compile the published Kotlin/Native bindings; the framework itself is not shipped in
// the gateway klib, and a host resolves the same pinned package independently through SwiftPM,
// which is why no checksum is pinned here (the task logs the archive's SHA-256 regardless).
// Requires network access at producer-build time.
val fetchRazorpayXcFramework = tasks.register("fetchRazorpayXcFramework", FetchXcFramework::class.java) {
    vendorVersion.set(iosVendorSdkVersion)
    frameworkName.set("razorpay-pod-$iosVendorSdkVersion/Pod")
    downloadUrl.set("https://codeload.github.com/razorpay/razorpay-pod/zip/refs/tags/$iosVendorSdkVersion")
    outputDirectory.set(layout.buildDirectory.dir("vendorXcFrameworks/RazorpayPod"))
}
val razorpayPodDir = fetchRazorpayXcFramework.map {
    layout.buildDirectory.dir("vendorXcFrameworks/RazorpayPod").get()
}
// Every generated cinterop-processing task must run fetchRazorpayXcFramework first —
// cinterops are configured below via plain compilerOpts strings, so Gradle can't infer
// this dependency on its own.
tasks.matching { it.name.startsWith("cinteropRazorpay") }.configureEach {
    // dependsOn only orders these two; without a declared input the bindings stay UP-TO-DATE
    // across a vendor bump — exactly when the ObjC surface changes — and iosMain compiles against
    // the previous version's interface. The pinned version fully determines the fetched headers,
    // so tracking it is as precise as snapshotting the xcframework and far cheaper than hashing
    // a tree that size on every build.
    inputs.property("razorpayPodVersion", iosVendorSdkVersion)
    dependsOn(fetchRazorpayXcFramework)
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
        namespace = "com.lokalapps.sdk.payment.checkout"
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

    // Direct Kotlin/Native cinterops against the fetched RazorpayStandard.xcframework and
    // RazorpayCore.xcframework. Razorpay.def's `package = vendor.razorpay` is where the
    // generated bindings land, so iosMain imports `vendor.razorpay.*`. No `framework {}`
    // block here: only the CONSUMER (e.g. composeApp) needs to assemble an XCFramework —
    // this module just needs to compile, and ships as a plain klib on Maven like every
    // other target.
    iosArm64 {
        compilations.getByName("main").cinterops.create("Razorpay") {
            defFile(project.file("src/nativeInterop/cinterop/Razorpay.def"))
            compilerOpts(
                "-fmodules",
                "-F${razorpayPodDir.get().asFile}/RazorpayStandard.xcframework/ios-arm64",
                "-F${razorpayPodDir.get().asFile}/core/RazorpayCore.xcframework/ios-arm64",
            )
        }
    }
    iosSimulatorArm64 {
        compilations.getByName("main").cinterops.create("Razorpay") {
            defFile(project.file("src/nativeInterop/cinterop/Razorpay.def"))
            compilerOpts(
                "-fmodules",
                "-F${razorpayPodDir.get().asFile}/RazorpayStandard.xcframework/ios-arm64_x86_64-simulator",
                "-F${razorpayPodDir.get().asFile}/core/RazorpayCore.xcframework/ios-arm64_x86_64-simulator",
            )
        }
    }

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
                // implementation, not api: Razorpay is fully encapsulated behind
                // the internal RazorpayCheckoutActivity proxy — no public SDK type
                // exposes a Razorpay class, so consumers don't need it on their
                // compile classpath (it's still there transitively at runtime).
                implementation(libs.razorpay.checkout)
            }
        }
        iosMain {
            kotlin.srcDir(generateIosVendorVersion)
        }
    }
}
