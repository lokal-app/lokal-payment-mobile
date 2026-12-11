import com.lokalapps.sdk.payment.buildsrc.registerOwnedModuleTask

plugins {
    id("org.jetbrains.kotlin.jvm")
    `maven-publish`
}

// Gateway-specific group so the bare `host-android-contributor` artifactId doesn't
// collide with any other gateway's Android contributor — mirrors the sibling
// :gateways:juspay:host-contributor.
group = "com.lokalapps.sdk.payment.juspay"

kotlin {
    jvmToolchain(11)
}

// Deliberately no dependency on in.juspay:hypersdk.plugin: this jar rides the Payment plugin's
// settings classpath, which must resolve from generic repositories only, and Juspay's plugin
// lives on the repository JuspaySettingsContributor adds. That contributor puts the plugin on
// the root project's buildscript classpath instead (subprojects inherit it), and JuspayHostAndroidContributor applies it by
// id and configures its extension by name.
dependencies {
    // The Android host SPI (LokalGatewayHostAndroidContributor) this contributor
    // implements. Depended on rather than srcDir'd so exactly one copy of the SPI
    // type exists across the plugin and every contributor.
    implementation(project(":gradle-plugins:host-android-spi"))
    // Gradle API for org.gradle.api.* used by the contributor; provided by the Gradle
    // runtime on the host's buildscript classpath, never a published dep.
    compileOnly(gradleApi())
}

// Bakes the owning gateway module name (this module's parent, `juspay`) into an
// OWNED_MODULE constant, so JuspayHostAndroidContributor.module can't drift from the
// artifactId Core gates on. Same codegen idiom as the iOS host-contributor.
val generateOwnedModule = registerOwnedModuleTask(
    taskName = "generateOwnedModule",
    packageName = "com.lokalapps.sdk.payment.juspay.host",
)

sourceSets.main {
    kotlin.srcDir(generateOwnedModule)
}

// Not a Gradle plugin a host applies (no `java-gradle-plugin`): a plain contributor jar
// the `com.lokalapps.sdk.payment.settings` plugin bundles and discovers via
// ServiceLoader. Published at its module coordinate so the plugin's POM can pull it onto
// the host's settings classpath from Maven.
publishing {
    publications {
        create<MavenPublication>("maven") {
            from(components["java"])
        }
    }
}
