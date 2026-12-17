# Lokal Payment mobile

Payments for Lokal's apps, on Android and iOS. The app's backend creates an order and names the gateway for it; the app passes that order to one call, `pay(order)`. Payment runs the gateway, and reports the outcome in one shape whichever gateway it was: success, pending, failure or cancelled, with the body to send back to the backend.

- [`kmp/sdk/`](kmp/sdk/README.md): the SDK, in Kotlin Multiplatform, and its Gradle plugin. Published under the Maven group `com.lokalapps.sdk.payment`.
- [`kmp/compose-consumer/`](kmp/compose-consumer/README.md): a Compose Multiplatform demo app. It uses the SDK the way an app does, from Maven by version.
- [`react-native/`](react-native/README.md): the Expo package `@lokal-dev/react-native-payment` (`lokal-payment-expo-sdk/`) and its test app (`expo-consumer/`).

Payment is built on [Lokal Core](https://github.com/lokal-app/lokal-core-mobile), which every Lokal SDK in an app shares: Payment logs through Core's logger and builds into the app with Core's Gradle plugins.

## Gateways

Each gateway is a module of its own. An app includes the ones it uses, and the rest stay out of its build.

| Gateway | The order's `gateway_checkout` | Android | iOS |
|---|---|---|---|
| Razorpay Checkout | `razorpay_checkout` | Yes | Yes |
| Razorpay Custom UI | `razorpay_custom_ui` | Yes | No |
| UPI intent | `upi_intent` | Yes | Yes |
| Juspay | `juspay` | Yes | Yes |
| Web checkout | `web_checkout` | Yes | Yes |
| In-app purchase | `native_iap` | No | Yes |

`gatewayStatus()` says which of the app's gateways can pay now, and lists one that can't with the reason: Razorpay Custom UI on iOS, in-app purchase on Android, Juspay before the app has configured it. A gateway the app's build left out is in neither list. An app that includes Juspay gives its own Juspay client id at build time.

Payment holds no keys and makes no network calls of its own; the gateways' SDKs and the web checkout page make theirs. Everything a gateway needs for a payment comes in the order, from the app's backend.

## Use it in an app

- A Kotlin Multiplatform app: [`kmp/sdk/docs/integrating-the-sdk.md`](kmp/sdk/docs/integrating-the-sdk.md).
- An Expo (React Native) app: [`react-native/lokal-payment-expo-sdk/README.md`](react-native/lokal-payment-expo-sdk/README.md).

## Status

Payment is before 1.0. Its version is `version` in [`kmp/sdk/gradle.properties`](kmp/sdk/gradle.properties), and the React Native package has the same one. [CHANGELOG.md](CHANGELOG.md) lists the releases.

Payment is published to Lokal's Maven repository, `https://maven.getlokalapp.com` ([how it's kept](https://github.com/lokal-app/maven)), as Core is. A Gradle project adds it in `settings.gradle.kts`, for plugins and for libraries, ahead of the public repositories:

```kotlin
pluginManagement {
    repositories {
        maven("https://maven.getlokalapp.com")
        google()
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories {
        maven("https://maven.getlokalapp.com")
        google()
        mavenCentral()
    }
}
```

A React Native app adds nothing: Core's config plugin writes these lines.

Within a line of versions (`0.<minor>` before 1.0, the major version after), Payment's public API only grows. The API is kept in the `api/` folders, and a release that removes or changes a line of it must start a new line. A release candidate, such as `1.0.0-rc.1`, promises nothing yet: its API can still change until `1.0.0`.

## Requirements

| | |
|---|---|
| Android | `minSdk` 24, compiled with SDK 36 |
| iOS | 15.1 or newer. Devices, and the simulator on Apple Silicon Macs: there is no build for the Intel simulator. |
| Kotlin | An Android or Kotlin Multiplatform app: Kotlin 2.1 or newer. |
| React Native | Expo SDK 54 or newer |
| Lokal Core | The version `lokal-core-sdk` names in [`kmp/sdk/gradle/libs.versions.toml`](kmp/sdk/gradle/libs.versions.toml), or a newer one of the same major version |
| To build this repository | JDK 17 or newer, Android SDK 36, Xcode, Node |

## Build locally

The SDK's tests and API check. `allTests` runs every module's common, Android and iOS simulator tests, so it needs Xcode:

```sh
cd kmp/sdk
./gradlew allTests checkKotlinAbi
```

The React Native package's tests:

```sh
cd react-native
npm install
npm --workspace @lokal-dev/react-native-payment test
```

The demo and the test app take the SDK from Maven by version, not from `kmp/sdk/`'s sources, so they need that version: from Lokal's Maven repository once it's released, or built into Maven Local, where both look first:

```sh
cd kmp/sdk && ./gradlew publishToMavenLocal
```

```sh
cd kmp/compose-consumer
./gradlew :androidApp:assembleDebug
```

[`kmp/compose-consumer/README.md`](kmp/compose-consumer/README.md) has the iOS steps, and [`react-native/README.md`](react-native/README.md) the test app's.

## Contributing

[CONTRIBUTING.md](CONTRIBUTING.md) says how to build, test and send a change, and how to add a gateway. To report a security problem, see [SECURITY.md](SECURITY.md).

## Licence

[Apache License 2.0](LICENSE). The gateways' own SDKs (Razorpay's, Juspay's) are not part of this repository: an app's build takes them from where each vendor publishes them, under the vendor's terms.
