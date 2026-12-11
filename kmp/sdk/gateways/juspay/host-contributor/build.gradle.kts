import com.lokalapps.sdk.payment.buildsrc.registerOwnedModuleTask
import com.lokalapps.sdk.payment.buildsrc.registerVendorVersionTask

plugins {
    id("org.jetbrains.kotlin.jvm")
    `maven-publish`
}

// Gateway-specific group so the bare `host-contributor` artifactId doesn't
// collide with other gateways' contributors — mirrors :razorpay-checkout's.
group = "com.lokalapps.sdk.payment.juspay"

kotlin {
    jvmToolchain(11)
}

dependencies {
    // The host SPI (LokalGatewayHostContributor) this contributor implements.
    implementation(project(":gradle-plugins:host-spi"))
    // Gradle API for org.gradle.api.* used by the contributor; provided by the
    // Gradle runtime on the host's buildscript classpath, never a published dep.
    compileOnly(gradleApi())
}

// Bakes gradle/libs.versions.toml's juspay-spm-ios entry into a VENDOR_SDK_VERSION
// constant this contributor pins the generated Package.swift's `.package(url:, exact:)`
// to — the same catalog entry :juspay fetches its cinterop xcframework at, so the linked
// hypersdk-ios package can't drift from the bindings the host consumes. Same mechanism as
// :razorpay-checkout's contributor, kept in its own package (…juspay.host) so the two
// contributor jars never collide on one classpath.
val generatePackageVersion = registerVendorVersionTask(
    taskName = "generatePackageVersion",
    packageName = "com.lokalapps.sdk.payment.juspay.host",
    vendorSdkVersion = libs.versions.juspay.spm.ios.get(),
    asActual = false,
)

// Bakes the owning gateway module name (this module's parent, `juspay`) into an
// OWNED_MODULE constant, so JuspayHostContributor.module can't drift from the artifactId
// the Payment plugin gates on. Same codegen idiom as generatePackageVersion above.
val generateOwnedModule = registerOwnedModuleTask(
    taskName = "generateOwnedModule",
    packageName = "com.lokalapps.sdk.payment.juspay.host",
)

sourceSets.main {
    kotlin.srcDir(generatePackageVersion)
    kotlin.srcDir(generateOwnedModule)
}

// Not a Gradle plugin a host applies: a plain contributor jar the
// `com.lokalapps.sdk.payment.settings` plugin bundles and discovers via
// ServiceLoader (see JuspayHostContributor). Published at its module coordinate so the
// plugin's POM can pull it onto the host's settings classpath from Maven.
publishing {
    publications {
        create<MavenPublication>("maven") {
            from(components["java"])
        }
    }
}
