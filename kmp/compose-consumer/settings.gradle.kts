rootProject.name = "LokalPaymentSDKDemo"
enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

pluginManagement {
    repositories {
        // Payment built on this computer (publishToMavenLocal) comes from Maven Local, for Lokal's
        // groups only; Core and released versions come from Lokal's Maven repository.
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
    // Core's settings plugin runs every Lokal SDK's settings-phase setup; naming Payment here puts its jar
    // on the settings classpath, where Core's plugins find it from any module.
    id("com.lokalapps.sdk.core.settings") version "1.0.0-rc.5"
    id("com.lokalapps.sdk.payment.settings") version "0.1.0-alpha.5"
}

dependencyResolutionManagement {
    repositories {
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
    }
}

include(":composeApp")
include(":androidApp")
