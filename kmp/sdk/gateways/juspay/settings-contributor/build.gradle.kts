plugins {
    id("org.jetbrains.kotlin.jvm")
    `maven-publish`
}

group = "com.lokalapps.sdk.payment"

kotlin {
    jvmToolchain(11)
}

// Deliberately no dependency on in.juspay:hypersdk.plugin or anything else
// juspay-specific: this contributor's whole job is to add in.juspay's Maven repo to
// a host's settings.gradle.kts, so it must itself resolve via generic repos only
// (Lokal's Maven repository here) — otherwise loading it would need the very repo it exists to add.
dependencies {
    // Core's settings-phase SPI (SdkSettingsContributor) this contributor implements; Core's
    // settings plugin discovers it from the settings classpath, which the Payment plugin's jar puts it on.
    implementation(libs.lokal.sdk.settings.spi)
    // Gradle API for org.gradle.api.initialization.Settings used by the contributor;
    // provided by the Gradle runtime on the host's settings classpath, never a
    // published dep.
    compileOnly(gradleApi())
}

// A plain contributor jar, NOT a Gradle plugin (no `java-gradle-plugin`): bundled by
// :gradle-plugins:payment-plugin and discovered via ServiceLoader by Core's settings plugin,
// never applied by id.
publishing {
    publications {
        create<MavenPublication>("maven") {
            from(components["java"])
        }
    }
}
