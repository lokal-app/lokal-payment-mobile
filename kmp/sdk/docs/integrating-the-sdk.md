# Using Payment in a Kotlin Multiplatform app

This guide adds Payment to a Kotlin Multiplatform app whose UI is Compose Multiplatform, on Android and iOS. An Expo (React Native) app uses the package instead: see [`react-native/lokal-payment-expo-sdk/README.md`](../../../react-native/lokal-payment-expo-sdk/README.md).

Three pages cover a Kotlin Multiplatform app:

- This guide: the build setup, and why each step is there.
- [`host-integration-runbook.md`](host-integration-runbook.md): the same setup as a checklist, one edit at a time.
- [`host-glue-code.md`](host-glue-code.md): the Kotlin the app writes to start a payment and handle its result.

To add a gateway to the SDK itself, read [`adding-a-new-gateway.md`](adding-a-new-gateway.md).

In the snippets, `<version>` is the Payment release you're installing, and `<core-version>` is the Lokal Core version that release was built on, or a newer one of the same major version. The sources in this repository are built on Core `1.0.0-rc.7`. The paths and names in the snippets are the demo's, [`kmp/compose-consumer/`](../../compose-consumer/README.md): use your app's own.

## How it fits together

The app has one shared Kotlin Multiplatform module, `composeApp` in the demo. Payment reaches it through Lokal Core's Gradle plugins, which every Lokal SDK in an app shares:

| Where | What the app applies | What it does |
|---|---|---|
| `settings.gradle.kts` | `com.lokalapps.sdk.core.settings` and `com.lokalapps.sdk.payment.settings` | Naming Payment's plugin here is all the app does to add Payment's build code. Core's plugins find it from every module. |
| The shared module | `com.lokalapps.sdk.core.host` | The app lists its gateways in `lokalSdkHost { payment { } }`. Payment's libraries are added to `commonMain`, and the iOS side is generated. |
| The Android app module | `com.lokalapps.sdk.core.host-android` | Runs the setup a gateway needs in the application module itself, such as Juspay's Gradle plugin. |

On iOS the shared module builds one XCFramework. Core's host plugin writes a local Swift package around it at `<module>/build/lokal/LokalSdkUmbrella/`, with the Swift packages the selected gateways need (Razorpay's, Juspay's) and the Swift source of the in-app purchase gateway. The Xcode project links that one package. iOS uses Swift Package Manager only: there is no CocoaPods setup.

## Requirements

| | |
|---|---|
| Android | `minSdk` 24, compiled with SDK 36 or newer |
| iOS | A deployment target of 15.1 or newer. The targets are `iosArm64` and `iosSimulatorArm64`, so the simulator needs an Apple Silicon Mac. |
| The app | A Kotlin Multiplatform module. Core's host plugin stops the build on a module without the Kotlin Multiplatform plugin. |

The repository's [README](../../../README.md#requirements) lists the rest.

## 1. Repositories and the settings plugins

In `settings.gradle.kts`, add Lokal's Maven repository for plugins and for libraries, and name both settings plugins:

```kotlin
pluginManagement {
    repositories {
        maven("https://maven.getlokalapp.com")
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

plugins {
    id("com.lokalapps.sdk.core.settings") version "<core-version>"
    id("com.lokalapps.sdk.payment.settings") version "<version>"
}

dependencyResolutionManagement {
    repositories {
        maven("https://maven.getlokalapp.com")
        google()
        mavenCentral()
    }
}
```

- **Both plugins are needed.** Core's settings plugin runs the setup Payment's gateways need at this stage. Payment's plugin stops the build when Core's is missing.
- **This is the only place the app writes Payment's version.** Every Payment library is added at this plugin's version, so the gateways can't be at different versions.
- **The app adds no repository for a gateway.** Juspay's Maven repository is added for you.
- **A repository filtered by group** must let through every group that starts with `com.lokalapps`. Payment's plugin and its gateways' build code are published under sub-groups of `com.lokalapps.sdk.payment` (`.settings`, `.juspay`, `.razorpay`, `.nativeiap`). The demo's filter is `includeGroupByRegex("com\\.lokalapps(\\..*)?")`.

## 2. The shared module

Add Core's host plugins to the version catalog, `gradle/libs.versions.toml`:

```toml
[versions]
lokalCoreSdk = "<core-version>"

[plugins]
lokal-core-host = { id = "com.lokalapps.sdk.core.host", version.ref = "lokalCoreSdk" }
lokal-core-host-android = { id = "com.lokalapps.sdk.core.host-android", version.ref = "lokalCoreSdk" }
```

Core's three plugins must be at one version. The build stops, naming both versions, when the settings plugin and a host plugin differ.

In the shared module's `build.gradle.kts`, apply the host plugin, describe the iOS app, list the gateways, and build an XCFramework with the same name:

```kotlin
import com.lokalapps.sdk.payment.host.LokalGateway.*
import org.jetbrains.kotlin.gradle.plugin.mpp.apple.XCFramework

plugins {
    // The app's own Kotlin Multiplatform, Android library and Compose plugins, then:
    alias(libs.plugins.lokal.core.host)
}

val hostXcFrameworkName = "LokalPaymentSDKDemo"

lokalSdkHost {
    ios {
        xcFrameworkName = hostXcFrameworkName
        xcodeProject = "../iosApp/iosApp.xcodeproj"
        infoPlist = "../iosApp/iosApp/Info.plist"
    }
    payment {
        gateways = listOf(RAZORPAY_CHECKOUT, UPI_INTENT)
    }
}

kotlin {
    val xcf = XCFramework(hostXcFrameworkName)
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = hostXcFrameworkName
            isStatic = true
            xcf.add(this)
        }
    }
}
```

- **`payment { }` is there because the settings file names Payment's plugin.** The import gives the gateway names. Without the settings plugin, neither resolves.
- **The app declares no Payment dependency.** For the list above, the plugin adds `com.lokalapps.sdk.payment:shared`, one library per gateway and Core's runtime to `commonMain`, as `api` dependencies. They are exported from the iOS framework too. Leave `implementation("com.lokalapps.sdk.payment:…")` lines out: with an empty `gateways` list they stop the build.
- **`kotlinx.coroutines` and `kotlinx.serialization`'s JSON come with Payment,** since their types are in its API (`paymentEvents` is a `SharedFlow`, a result carries `JsonObject`s). Declare them yourself only to choose their versions.
- **`xcFrameworkName` and `XCFramework(…)` must be the same name.** The plugin builds the framework with the task `assemble<name>DebugXCFramework` or `assemble<name>ReleaseXCFramework`, which Kotlin names after the `XCFramework`.
- **An app with no iOS targets** leaves `ios { }` out and keeps `payment { }`. With iOS targets, a missing `xcFrameworkName` stops the build.

### The gateways

List only the gateways the app uses. One that's left out adds nothing to either platform's build.

| In `gateways` | The order's `gateway_checkout` | Android | iOS |
|---|---|---|---|
| `RAZORPAY_CHECKOUT` | `razorpay_checkout` | Yes | Yes |
| `RAZORPAY_CUSTOM_UI` | `razorpay_custom_ui` | Yes | No |
| `UPI_INTENT` | `upi_intent` | Yes | Yes |
| `JUSPAY` | `juspay` | Yes | Yes |
| `WEB_CHECKOUT` | `web_checkout` | Yes | Yes |
| `NATIVE_IAP` | `native_iap` | No | Yes |

A gateway that is in the list but not supported on a platform still builds there. At runtime `gatewayStatus()` lists it as unavailable with the reason code `unsupported_platform`, and a payment for it ends in a failure with that code.

### What `ios { }` takes

Paths are relative to the shared module.

| Property | What it is |
|---|---|
| `xcFrameworkName` | The framework's name, and the module Swift imports. Required when the module has iOS targets. |
| `xcodeProject` | The app's `.xcodeproj`. With it set, each Gradle sync adds the Swift package, the gateways' resource files and the build pre-action to the project. Leave it unset for a project that XcodeGen or Tuist generates (see [below](#a-project-that-xcodegen-or-tuist-generates)). |
| `infoPlist` | The `Info.plist` file the app target uses. With it set, each sync adds the URL schemes of UPI apps to `LSApplicationQueriesSchemes`. It must be a file that exists. |
| `schemes` | The shared `.xcscheme` files that get the pre-action. Unset, the plugin finds the shared schemes that build the app target. An empty list leaves every scheme alone. |
| `minimumVersion` | The app's iOS deployment target. Unset, it's read from `xcodeProject`. Set it when there is no Xcode project to read, or when the build says it can't read the target. |

Core's README has the full account of these settings: [Host configuration](https://github.com/lokal-app/lokal-core-mobile/blob/main/kmp/README.md#host-configuration).

## 3. The Android app module

Apply Core's Android host plugin to the application module, the one with `com.android.application`:

```kotlin
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.lokal.core.host.android)
}

dependencies {
    implementation(project(":composeApp"))
}
```

Some gateways need setup in the application module itself: Juspay's own Gradle plugin has to be applied there. Core does that, only for the gateways the app includes. The plugin also checks that the app's Core version suits each Lokal SDK.

The manifest needs nothing. Each gateway's Activity, its startup entry and the `<queries>` for UPI apps come from the libraries' own manifests. Gateways register themselves when the app starts, through AndroidX App Startup, so an app must not remove App Startup's `InitializationProvider`.

If the build stops with `Lokal SDKs: ... waits for :androidApp to be evaluated first`, set `lokalSdkProjects` as Core's README describes: [Which SDK modules get their Android setup](https://github.com/lokal-app/lokal-core-mobile/blob/main/kmp/README.md#which-sdk-modules-get-their-android-setup).

## 4. iOS

### Build the framework once

```sh
./gradlew :composeApp:lokalStageKotlinXCFrameworkDebug
```

Run this once after cloning, before the first build in Xcode. Xcode checks that the Swift package's framework exists while it resolves packages, which is before any build step can run. The task builds the Debug framework and puts it at `<module>/build/XCFrameworks/current/`, where the package looks for it. `lokalStageKotlinXCFrameworkRelease` does the same with the Release framework.

### What a sync adds to the Xcode project

With `xcodeProject` and `infoPlist` set, each Gradle sync:

- adds the local Swift package at `<module>/build/lokal/LokalSdkUmbrella` to the project, and its product, `LokalSdkUmbrella`, to the app target;
- adds the files a gateway bundles to the app target's resources (Juspay's two config files);
- adds one pre-action, `Lokal SDK build tools prebuild`, to the Build step of each shared scheme that builds the app target;
- adds the URL schemes of UPI apps to `LSApplicationQueriesSchemes` in the `Info.plist`.

A sync that finds all of it in place changes nothing. Only shared schemes are changed (`xcshareddata/xcschemes`), never a scheme under `xcuserdata`.

Everything the plugin added is written to `lokal-sdk-host.json`, beside the `.xcodeproj`. Commit it with the project: it's how the plugin tells its own additions from the app's, and takes out what a removed gateway no longer needs. Before removing the plugin, run `./gradlew :composeApp:lokalCleanIosHost`, which takes out everything the file lists. More in Core's README: [What the plugin adds to the app's iOS files](https://github.com/lokal-app/lokal-core-mobile/blob/main/kmp/README.md#what-the-plugin-adds-to-the-apps-ios-files).

### What links and what Swift imports

| | Name |
|---|---|
| The app target links the package product | `LokalSdkUmbrella` |
| Swift imports the framework | The `xcFrameworkName`, `LokalPaymentSDKDemo` in the demo |

```swift
import LokalPaymentSDKDemo
```

### Every build after that

Build in Xcode. The pre-action runs `<module>/build/lokal/LokalSdkUmbrella/lokal-prebuild.sh`, which runs Gradle to build the framework again and put it in place: Debug for an Xcode configuration whose name starts with `Debug`, Release for any other. So a Kotlin change needs no Gradle command by hand, and an archive gets the Release framework.

The same script runs each gateway's own build step, such as Juspay's. They are written to `prebuild.d/` beside it, so a new gateway needs no change to the scheme.

A CI job that builds the framework itself sets the environment variable `LOKAL_SKIP_KOTLIN_ASSEMBLE`. The pre-action then leaves the staged framework as it is, so the job must run `lokalStageKotlinXCFrameworkRelease` (or `Debug`) first.

### A project that XcodeGen or Tuist generates

Such a project is written again from its spec, so the plugin must not edit it. Leave `xcodeProject` unset, set `minimumVersion` to the app's deployment target, and put these in the spec:

- the local Swift package at `<module>/build/lokal/LokalSdkUmbrella`, with its product `LokalSdkUmbrella` on the app target;
- a Build pre-action on the app's scheme that runs `<module>/build/lokal/LokalSdkUmbrella/lokal-prebuild.sh`, with its build settings provided from the app target;
- for Juspay, `MerchantConfig.json` and `LokalJuspayConfig.json` in the app target's resources. Without `xcodeProject`, they are written to `../iosApp`, relative to the shared module, and that folder must exist.

`infoPlist` can still point at a plist file kept in the repository. Without it, add the UPI apps' URL schemes to `LSApplicationQueriesSchemes` yourself. The list is `BASELINE_UPI_QUERY_SCHEMES` in [`PaymentHostContributions.kt`](../gradle-plugins/payment-plugin/src/main/kotlin/com/lokalapps/sdk/payment/shared/PaymentHostContributions.kt).

## 5. What each gateway needs

Razorpay Checkout, UPI intent, web checkout and in-app purchase need nothing beyond the steps above.

### Juspay

Juspay needs the app's own client id, the one Juspay registered for it, as the Gradle property `juspayClientId`. Any of these sets it:

```properties
# gradle.properties
juspayClientId=<your-juspay-client-id>
```

```sh
./gradlew :androidApp:assembleDebug -PjuspayClientId=<your-juspay-client-id>
```

The environment variable `ORG_GRADLE_PROJECT_juspayClientId` does the same.

With `JUSPAY` in `gateways` and no id, the build stops on both platforms and names the property. A build that must also work without an id leaves Juspay out of the list, as the demo does:

```kotlin
val juspayIncluded = providers.gradleProperty("juspayClientId").orNull?.isNotBlank() == true

lokalSdkHost {
    payment {
        gateways = listOfNotNull(RAZORPAY_CHECKOUT, JUSPAY.takeIf { juspayIncluded })
    }
}
```

Code that calls `JuspaySdk` doesn't compile in a build without Juspay. The demo keeps that one call in a source folder it adds only when Juspay is included (`composeApp/src/optional/juspay/`).

On Android:

- The application module must apply `com.lokalapps.sdk.core.host-android` (step 3). It applies Juspay's Gradle plugin there and passes the id on.
- The Activity on screen must be a `FragmentActivity`, such as `AppCompatActivity`. Otherwise a Juspay payment fails with the code `juspay_activity_unavailable`.

On iOS:

- Each sync writes `MerchantConfig.json` and `LokalJuspayConfig.json` into the folder that holds the `.xcodeproj`, and adds both to the app target's resources. Both hold the client id. The demo keeps them out of git.
- Both files must be in the built app. Without `LokalJuspayConfig.json` there, `JuspaySdk.configure` throws, with a message that names the file.
- The pre-action runs Juspay's own script, `Fuse.rb`, with `ruby`. It downloads the assets for the client id, so the first build needs the network. The script also adds Juspay's URL schemes to the app's `Info.plist`, for which it uses the `xcodeproj` Ruby gem (`gem install xcodeproj`).

At runtime the app calls `JuspaySdk.configure` once before a Juspay payment: see [`host-glue-code.md`](host-glue-code.md#juspay).

### UPI apps on iOS

iOS reports an app as installed only when the app's `Info.plist` lists that app's URL scheme under `LSApplicationQueriesSchemes`. Payment adds the UPI apps' schemes to the file `infoPlist` points at, for every app, whichever gateways it uses: `installedUpiApps()` needs them too. It adds what's missing and leaves the app's own entries alone.

### Razorpay Custom UI with Android Gradle Plugin 9

The demo sets this in `gradle.properties`:

```properties
android.uniquePackageNames=false
```

Two of Razorpay's Android libraries declare the same package name, `com.razorpay`. Android Gradle Plugin 9 treats that as an error unless this property turns the check back into a warning.

## 6. Call the SDK

The build is done. [`host-glue-code.md`](host-glue-code.md) has the code: one long-lived collector of `LokalPaymentSdk.paymentEvents`, then `LokalPaymentSdk.pay(order)` with the order the backend created.

## What a sync logs

Core's host plugin says what it changed in the Gradle sync log, each line once, on the sync that made the change:

```text
LokalCoreSDK: wired local package 'LokalSdkUmbrella' into …/project.pbxproj
LokalCoreSDK: wired resource 'LokalJuspayConfig.json' into …/project.pbxproj
LokalCoreSDK: registered the prebuild pre-action in …/iosApp.xcscheme
LokalCoreSDK: merged 34 Info.plist value(s) into …/Info.plist
```

## When the build fails

| What you see | Why, and what to do |
|---|---|
| A plugin or library under `com.lokalapps…` can't be found | `https://maven.getlokalapp.com` is missing from `pluginManagement` or from `dependencyResolutionManagement`, a group filter keeps it out, or the version isn't published. |
| `Apply 'com.lokalapps.sdk.core.settings' in settings.gradle.kts alongside 'com.lokalapps.sdk.payment.settings'` | Core's settings plugin is missing from `settings.gradle.kts`. |
| The build stops and names two Core versions | Core's settings plugin and a host plugin differ, or Payment was built on a newer Core than the app's. Put all three Core plugins at one version, at least the one Payment was built on. |
| `payment { }` or the gateway names don't resolve in the build script | `com.lokalapps.sdk.payment.settings` isn't in `settings.gradle.kts`, or Core's host plugin isn't applied in the module's `plugins { }` block. |
| `Set lokalSdkHost { ios { xcFrameworkName = "YourHostFramework" } }` | The module has iOS targets and no `xcFrameworkName`. |
| `Gateway modules are selected through 'lokalSdkHost { payment { gateways = listOf(…) } }', not declared as dependencies` | The module declares Payment's gateway libraries itself and `gateways` is empty. Remove the dependency lines and list the gateways. |
| `Host imports :juspay but has not set the 'juspayClientId' gradle property`, or `Juspay requires the 'juspayClientId' Gradle property` | `JUSPAY` is in `gateways` and no client id is set. Set the property, or take Juspay out of the list. |
| `lokalSdkHost { ios { xcodeProject = "…" } } does not resolve to a .xcodeproj`, or the same for `infoPlist` and a file | The path is wrong. Both are relative to the shared module. |
| `The app's iOS deployment target is …, and Lokal Core needs iOS 15.1 or later` | Raise the app target's deployment target. |
| `Can't read the app's iOS deployment target from …` | The project sets it to something that isn't a plain version. Set `minimumVersion` in `ios { }`. |
| `LokalCoreSDK: found no shared scheme building the app target` | The app's scheme isn't shared, so the pre-action wasn't added. Share the scheme in Xcode and sync again, or list it in `schemes`. |
| Xcode can't resolve the local package on a new clone | The framework isn't built yet. Run `lokalStageKotlinXCFrameworkDebug` (step 4). |
| `error: Lokal Payment SDK could not find HyperSDK's Fuse.rb` | Xcode hasn't finished resolving packages. Read the package resolution step of the build log, and check the framework is built. |
| `error: Lokal Payment SDK: BUILD_DIR/PROJECT_DIR are not set` | A pre-action added by hand doesn't provide build settings. Set "Provide build settings from" to the app target. |
| A payment fails with the code `unsupported_gateway` | The order names a gateway that isn't in `gateways`. |

## Building the SDK from source

An app takes Payment and Core from `https://maven.getlokalapp.com`. Maven Local is only for trying a change to the SDK itself: publish it with `./gradlew publishToMavenLocal` in `kmp/sdk/`, and put Maven Local ahead of Lokal's repository in both repository blocks, for Lokal's groups only:

```kotlin
mavenLocal { content { includeGroupByRegex("com\\.lokalapps(\\..*)?") } }
```

The demo's `settings.gradle.kts` has these lines. [`kmp/sdk/README.md`](../README.md#try-a-change-in-an-app) says more.
