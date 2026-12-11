import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
}

group = "com.lokalapps.sdk.payment"

// Payment-specific test fixtures for every module's `commonTest`: the assertions over
// Core's RecordingLogger that check the SDK's report-don't-throw diagnostics
// (assertSingleNonFatal, assertNothingLogged, ...). The logger itself, runSdkTest and the
// JSON/wire-key fixtures come from Core's core-test-kit, which this module re-exports.
//
// Deliberately **no `maven-publish`**: this is build-time-only and must never reach a
// consumer's dependency graph. That is also why it carries Core's test kit (and so
// `kotlin-test`) as `api` in commonMain, which would be wrong for a shipped module.
//
// Must stay **cinterop-free**. Two gateway modules cannot link an iOS test binary
// because their bindings need vendor frameworks the SDK side never links;
// if this module ever gained a vendor
// cinterop it would spread that problem to every module's tests at once.
//
// Fixtures live in **commonMain**, not commonTest: a dependency's test source set is not
// visible to consumers, so anything other modules must import has to be main code here.

// Core's producer validates every KMP module's public ABI against api/ dumps. This module is
// never published, so nothing links against its binary and a dump would only be churn.
lokalSdk {
    uncheckedAbi("Test fixtures only; never published, no consumer links against it.")
}

kotlin {
    android {
        namespace = "com.lokalapps.sdk.payment.testkit"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()

        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_11)
        }

        withHostTest {}
    }

    // Same targets as the gateway modules, so a consumer's commonTest resolves this on
    // every platform its own tests run on.
    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain.dependencies {
            // api: the assertions here extend Core's RecordingLogger, so consumers see
            // that type (and kotlin-test, coroutines-test via Core's kit) through this module.
            api(libs.lokal.core.test.kit)
        }
        // Main source sets don't get kotlin-test's JUnit flavour automatically. Without this,
        // the Android host-test classpath resolves the bare `kotlin-test` jar once Core's
        // test kit is on it, and `kotlin.test.Test` is unresolved.
        androidMain.dependencies { api(kotlin("test-junit")) }
    }
}
