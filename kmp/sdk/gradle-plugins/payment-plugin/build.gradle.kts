plugins {
    id("org.jetbrains.kotlin.jvm")
    `java-gradle-plugin`
    `maven-publish`
}

group = "com.lokalapps.sdk.payment"

kotlin {
    jvmToolchain(11)
}

// This jar is named in the host's settings.gradle.kts, so it lives on the settings classpath. Two rules follow:
//
//  * Everything here resolves from generic repositories only. A settings contributor's job may be to ADD a
//    vendor repository (Juspay's), so nothing on this classpath may need that repository to load.
//  * Core's SPI jars only, never Core's plugin jars. Core's host plugin reads the Kotlin Gradle plugin's classes,
//    which the settings classpath cannot see; the host applies Core's plugins on its modules, at Core's version.
//
// Juspay's Android contributor applies in.juspay's own Gradle plugin, which only the first rule's forbidden repository
// serves; JuspaySettingsContributor puts that plugin on the root project's buildscript classpath instead, so the contributor
// itself needs no dependency on it and can ride this jar like every other.
dependencies {
    implementation(project(":gradle-plugins:host-spi"))
    implementation(project(":gradle-plugins:host-android-spi"))
    // Settings-phase contributors, run by Core's settings plugin.
    implementation(project(":gateways:juspay:settings-contributor"))
    // iOS host contributors, run by PaymentHostAdapter for the selected gateways.
    implementation(project(":gateways:razorpay-checkout:host-contributor"))
    implementation(project(":gateways:native-iap:host-contributor"))
    implementation(project(":gateways:juspay:host-contributor"))
    // Android host contributors, registered by PaymentHostAndroidAdapter and gated by Core.
    implementation(project(":gateways:juspay:host-android-contributor"))
}

// The plugin's own version is what every gateway coordinate is pinned to; the Core version is
// what the host's Core requirements are pinned to. Both come from this build, never from the host.
tasks.processResources {
    inputs.property("sdkVersion", project.version.toString())
    inputs.property("coreSdkVersion", libs.versions.lokal.core.sdk.get())
    filesMatching("payment-sdk-version.properties") {
        expand("sdkVersion" to project.version.toString(), "coreSdkVersion" to libs.versions.lokal.core.sdk.get())
    }
}

gradlePlugin {
    plugins {
        create("lokalPayment") {
            id = "com.lokalapps.sdk.payment.settings"
            implementationClass = "com.lokalapps.sdk.payment.shared.LokalPaymentPlugin"
        }
    }
}
