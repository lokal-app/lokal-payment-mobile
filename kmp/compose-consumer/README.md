# The Compose demo

A demo app for the [Payment SDK](../sdk/README.md), on Android and iOS. It takes the SDK the way an app does: from Maven by version on Android, and as a generated Swift package on iOS. It never refers to the SDK's sources, so it also shows that what's published works.

It is a console for trying gateways: pick a sample order, pay, and read the events and the result.

## What's here

| Folder | What it is |
|---|---|
| `composeApp/` | The shared Kotlin Multiplatform module, with the Compose Multiplatform UI. It applies Core's host plugin, `com.lokalapps.sdk.core.host`, which builds everything into one iOS framework, `LokalPaymentSDKDemo.xcframework`, and writes a Swift package for it at `composeApp/build/lokal/LokalSdkUmbrella/`. |
| `androidApp/` | The Android app. |
| `iosApp/` | The iOS app, in SwiftUI. Its Xcode project already has the Swift package above added, so a clone needs no Xcode setup. It imports `LokalPaymentSDKDemo`. |

Payment's settings plugin, `com.lokalapps.sdk.payment.settings`, is named once, in `settings.gradle.kts`, beside Core's.

## Before building

The demo pins one version of the SDK, in `settings.gradle.kts` and `gradle/libs.versions.toml`: the version the sources beside it have. Until that version is released, publish it to Maven Local, where the demo looks first for Lokal's groups:

```sh
cd ../sdk
./gradlew publishToMavenLocal
```

Do the same after a change to the SDK. A copy in Maven Local is used in place of the same version in Lokal's Maven repository.

### Juspay is optional

Juspay's build step downloads its assets by client id, and no id is kept in this repository. The demo builds without one: Juspay is then left out, and the console says so beside it.

To include Juspay, pass an id registered with Juspay as the `juspayClientId` Gradle property, on every Gradle command:

```sh
./gradlew :androidApp:assembleDebug -PjuspayClientId=<your-juspay-client-id>
```

The environment variable `ORG_GRADLE_PROJECT_juspayClientId` does the same. A line in `~/.gradle/gradle.properties` works too, but it applies to every project on the computer and overrides each project's own value.

Building with an id changes three tracked iOS files: Core's host plugin adds Juspay's two config files to `iosApp.xcodeproj` and records them in `iosApp/lokal-sdk-host.json`, and Xcode adds Juspay's package to `Package.resolved`. Don't commit those changes. A build without the id takes them out again.

## Build

Android:

```sh
./gradlew :androidApp:assembleDebug
```

iOS: build the framework and put it where the Swift package looks for it, then open the project and run. There is no `.xcworkspace`.

```sh
./gradlew :composeApp:lokalStageKotlinXCFrameworkRelease
open iosApp/iosApp.xcodeproj
```

Run that Gradle task first on a fresh clone: without it Xcode can't resolve the package. Run it again after a Kotlin change.

The simulator needs an Apple Silicon Mac. To run on an iPhone, pick your own team under **Signing & Capabilities** in Xcode first: the project carries none.

## Use the SDK in your own app

This demo is a worked example. The guide is [`kmp/sdk/docs/integrating-the-sdk.md`](../sdk/docs/integrating-the-sdk.md).
