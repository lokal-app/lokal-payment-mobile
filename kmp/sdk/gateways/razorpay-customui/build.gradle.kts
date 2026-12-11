import com.lokalapps.sdk.payment.buildsrc.registerModuleVersionTask
import com.lokalapps.sdk.payment.buildsrc.registerVendorVersionTask
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.kotlin.serialization)
    `maven-publish`
}

group = "com.lokalapps.sdk.payment"


// This module drives Razorpay's Custom UI SDK (com.razorpay:customui) via
// Razorpay.submit() — the backend puts whatever payment-method payload it
// wants in gateway_checkout_config.data and this module hands it straight to submit().
// Android only: RazorpayCustomUiGatewayHandler is in androidMain. Razorpay's
// iOS Custom UI surface is a materially different, much larger integration
// (its own package, native PIN entry, token plugins) that this module does
// not implement. The Android implementation is a no-UI proxy suited to
// methods that hand off to an external app (e.g. UPI Intent); it renders no
// in-app method UI (card fields, OTP/3DS).
//
// iOS targets exist below purely so this module publishes an iOS variant —
// without one, Gradle can't resolve it from a consumer's commonMain at all
// (the consumer's iOS compile fails with "No matching variant... consumer
// needed platform.type 'native'").
// iosMain's only content is RazorpayCustomUiEagerInit.kt, which registers
// this gateway as unavailable (see LokalPaymentSdk.registerUnavailable) —
// there is no working iOS implementation.

// Bakes this module's version and the underlying razorpay-customui version it
// compiles Android against into androidMain, same pattern as :shared's
// generatePaymentSdkVersion — so GatewayMetadata can never drift from what
// this artifact was actually built as. Android-only (asActual = false): this
// gateway has no working iOS implementation, so there's no expect/actual
// split — just a bare const.
val generateModuleVersion = registerModuleVersionTask(
    taskName = "generateModuleVersion",
    packageName = "com.lokalapps.sdk.payment.customui",
)
val generateVendorVersion = registerVendorVersionTask(
    taskName = "generateVendorVersion",
    packageName = "com.lokalapps.sdk.payment.customui",
    vendorSdkVersion = libs.versions.razorpay.customui.get(),
    asActual = false,
)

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
        namespace = "com.lokalapps.sdk.payment.customui"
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

    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonTest.dependencies { implementation(project(":test-kit")) }
        commonMain {
            // Shared with iosMain too (not just androidMain): the iOS eager-init
            // hook reports MODULE_VERSION as part of its "unavailable"
            // registration, and a bare const has no platform dependency, so
            // there's no reason to duplicate the wiring per target.
            kotlin.srcDir(generateModuleVersion)
            dependencies {
                api(project(":shared"))
                implementation(kotlin("stdlib", libs.versions.published.kotlin.baseline.get()))
                implementation(libs.kotlinx.coroutines.core)
                implementation(libs.kotlinx.serialization.json)
            }
        }
        androidMain {
            kotlin.srcDir(generateVendorVersion)
            dependencies {
                // Not razorpay-checkout: the `Razorpay` class (submit()/setWebView(),
                // driving the Custom UI flow) lives in `com.razorpay:customui`, a
                // distinct Maven artifact from the one :razorpay-checkout depends on.
                implementation(libs.razorpay.customui)
            }
        }
    }
}
