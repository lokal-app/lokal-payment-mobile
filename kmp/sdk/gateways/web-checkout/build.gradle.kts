import com.lokalapps.sdk.payment.buildsrc.registerModuleVersionTask
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.kotlin.serialization)
    `maven-publish`
}

group = "com.lokalapps.sdk.payment"


// Hosted web-checkout gateway. Wraps no vendor SDK and needs no platform code of
// its own — it runs the backend-built hosted gateway page inside the :webview
// module and maps the page's reported events to PaymentResult. All logic lives
// in commonMain; the only per-platform files are the zero-host-code registration
// hooks (App Startup on Android, @EagerInitialization on iOS). Its
// Kotlin/Native code links into the host's framework, same as :upi-intent.

val generateModuleVersion = registerModuleVersionTask(
    taskName = "generateModuleVersion",
    packageName = "com.lokalapps.sdk.payment.webcheckout",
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
        namespace = "com.lokalapps.sdk.payment.webcheckout"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()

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
            kotlin.srcDir(generateModuleVersion)
            dependencies {
                // api: this module's public surface is a PaymentGatewayHandler
                // (a :shared type). :webview is used only internally to run the
                // page, so it's an implementation detail.
                api(project(":shared"))
                implementation(kotlin("stdlib", libs.versions.published.kotlin.baseline.get()))
                implementation(project(":webview"))
                implementation(libs.kotlinx.coroutines.core)
                implementation(libs.kotlinx.serialization.json)
            }
        }
    }
}
