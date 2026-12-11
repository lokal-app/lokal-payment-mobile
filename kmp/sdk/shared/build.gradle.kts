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


// Bakes this build's version (root gradle.properties) into commonMain as the
// constant behind LokalPaymentSdk.VERSION, so the runtime-visible SDK version
// can never drift from the published artifact version.
val generatePaymentSdkVersion = registerModuleVersionTask(
    taskName = "generatePaymentSdkVersion",
    packageName = "com.lokalapps.sdk.payment",
    constName = "PAYMENT_SDK_VERSION",
)

val publishedKotlinBaseline = KotlinVersion.fromVersion(
    libs.versions.published.kotlin.baseline.get().substringBeforeLast('.'),
)

kotlin {
    // What only Payment's own modules use isn't kept in api/: see PaymentModuleApi.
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
        namespace = "com.lokalapps.sdk.payment"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()

        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_11)
        }

        withHostTest {}
    }

    // Plain klib targets — no framework output. This module folds into the
    // consumer-assembled XCFramework; it ships as a klib on Maven like every gateway.
    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonTest.dependencies { implementation(project(":test-kit")) }
        commonMain {
            kotlin.srcDir(generatePaymentSdkVersion)
            dependencies {
                implementation(kotlin("stdlib", libs.versions.published.kotlin.baseline.get()))
                // api: the public API hands an app their types (paymentEvents is a SharedFlow; gatewayData,
                // metadata and resultBody() are JsonObjects), so an app must see them at its compile time.
                // As `implementation`, the Android artifact passed neither on, and an app that read a
                // JsonObject from Payment didn't compile unless it declared the library itself.
                api(libs.kotlinx.coroutines.core)
                api(libs.kotlinx.serialization.json)
            }
        }
        androidMain.dependencies {
            // api: OperationProxy takes the ComponentActivity it observes, so
            // androidx.activity is part of :shared's API and every proxy-Activity gateway inherits it
            // transitively rather than declaring it itself. ComponentActivity is what makes the
            // lifecycle observable per instance — see OperationProxy's kdoc for why that beats an
            // Application-level listener.
            api(libs.androidx.activity)
        }
    }
}

// BackendJsonFixtureTest reads a fixture the React Native package's tests read too, outside this module. Declared as
// an input so a change to it runs the test again, not a result from before the change.
tasks.withType<Test>().configureEach {
    inputs.file(rootDir.resolve("../../react-native/lokal-payment-expo-sdk/test-fixtures/backend-json.json"))
        .withPropertyName("backendJsonFixture")
        .withPathSensitivity(PathSensitivity.RELATIVE)
}
