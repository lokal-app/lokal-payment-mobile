import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.kotlin.serialization)
    `maven-publish`
}

group = "com.lokalapps.sdk.payment"


val publishedKotlinBaseline = KotlinVersion.fromVersion(
    libs.versions.published.kotlin.baseline.get().substringBeforeLast('.'),
)

kotlin {
    // This module's API is for Payment's own modules, so none of it is kept in api/: see PaymentModuleApi.
    @OptIn(org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation::class)
    abiValidation {
        filters { exclude { annotatedWith.add("com.lokalapps.sdk.payment.PaymentModuleApi") } }
    }
    compilerOptions {
        languageVersion.set(publishedKotlinBaseline)
        apiVersion.set(publishedKotlinBaseline)
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }

    android {
        namespace = "com.lokalapps.sdk.payment.webview"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()

        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_11)
        }

        withHostTest {}
    }

    // Plain klib targets — no framework output; folds into the consumer-assembled
    // XCFramework.
    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonTest.dependencies { implementation(project(":test-kit")) }
        commonMain.dependencies {
            // api: this module uses :shared's lenientJson, PaymentModuleApi marker and
            // SinglePendingOperation — same as every gateway.
            api(project(":shared"))
            implementation(kotlin("stdlib", libs.versions.published.kotlin.baseline.get()))
            implementation(libs.kotlinx.serialization.json)
        }
        androidMain.dependencies {
            // Window-insets / edge-to-edge handling for the proxy Activity's
            // WebView (ViewCompat/WindowCompat/WindowInsetsCompat). Views, no Compose.
            implementation(libs.androidx.core)
            implementation(libs.androidx.activity)
            implementation(libs.androidx.webkit)
        }
    }
}
