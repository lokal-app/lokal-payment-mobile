rootProject.name = "LokalPaymentSDK"
enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

pluginManagement {
    repositories {
        // Lokal Core SDK tooling (producer plugin + its compiler plugin) comes from Lokal's Maven
        // repository. Maven Local is ahead of it, for Lokal's groups only, so a Core built on this
        // computer is used before the published one.
        mavenLocal { content { includeGroupByRegex("com\\.lokalapps(\\..*)?") } }
        maven("https://maven.getlokalapp.com")
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositories {
        // Lokal Core SDK runtime (core-runtime, core-test-kit): the same two repositories.
        mavenLocal { content { includeGroupByRegex("com\\.lokalapps(\\..*)?") } }
        maven("https://maven.getlokalapp.com")
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        // Hosts the plain in.juspay:hypersdk/hyperinteg artifacts :juspay compiles
        // against (compileOnly) — public, no plugin required.
        maven("https://maven.juspay.in/jp-build-packages/hyper-sdk/")
    }
}

// Gateway-agnostic build plumbing: the SPI jars gateway contributors implement and the one Settings
// plugin a host names (it carries every contributor onto the settings classpath, where Core's
// plugins find them).
// Gateway-specific contributors live under their own gateway module
// (e.g. :gateways:juspay:host-contributor).
include(":gradle-plugins:host-spi")
include(":gradle-plugins:payment-plugin")
include(":gradle-plugins:host-android-spi")

// Core runtime + building blocks shared by the gateways.
include(":shared")
include(":webview")

// Test-only fixtures shared by every module's commonTest (assertions over Core's
// RecordingLogger; the logger and the JSON fixtures come from Core's test kit).
// Deliberately never published — see test-kit/build.gradle.kts.
include(":test-kit")

// Payment gateways / methods. Each gateway's own build-time contributors nest under it.
include(":gateways:razorpay-checkout")
include(":gateways:razorpay-checkout:host-contributor")
include(":gateways:razorpay-customui")
include(":gateways:native-iap")
include(":gateways:native-iap:host-contributor")
include(":gateways:upi-intent")
include(":gateways:web-checkout")
include(":gateways:juspay")
include(":gateways:juspay:host-android-contributor")
include(":gateways:juspay:settings-contributor")
include(":gateways:juspay:host-contributor")
