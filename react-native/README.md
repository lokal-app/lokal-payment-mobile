# Lokal Payment React Native SDK

To use the package in an app, read its own README: [`lokal-payment-expo-sdk/README.md`](./lokal-payment-expo-sdk/README.md), which npm shows too. This one is about how the package works and how to work on it.

This repository packages the Lokal Kotlin Multiplatform payment SDK as an Expo/React Native library, `@lokal-dev/react-native-payment`. Application code uses a JavaScript API; the package's Android and iOS modules translate those calls into the same KMP SDK.

The package builds on [`@lokal-dev/react-native-core`](https://github.com/lokal-app/lokal-core-mobile/blob/main/react-native/lokal-core-expo-sdk/README.md), which holds the app's one Kotlin project and the logger every Lokal SDK writes to. Payment adds its modules to that project through its own Gradle plugin; it has no Kotlin project, framework or logger of its own. Core's README (also installed at `node_modules/@lokal-dev/react-native-core/README.md`) explains the host mechanics (the project template, the Android include, the iOS framework build, the scheme pre-action). The documents here cover what Payment adds on top.

## Architecture documentation

Read the documentation in this order:

1. [System architecture](./docs/01-system-architecture.md) — ownership, components, and the complete connection map.
2. [Configuration and Expo prebuild](./docs/02-configuration-and-prebuild.md) — what the config plugin registers with Core and what it generates itself.
3. [Android build and runtime](./docs/03-android-build-and-runtime.md) — Gradle integration, dependency selection, initialization, calls, and events.
4. [iOS build and runtime](./docs/04-ios-build-and-runtime.md) — CocoaPods, the generated Swift package, the XCFramework, the Xcode pre-action, and SKIE.
5. [Bridge API, data, events, and logging](./docs/05-bridge-api-data-events-logging.md) — the public contract and both directions of communication.
6. [Gateways and dependency selection](./docs/06-gateways-and-dependency-selection.md) — how one gateway list changes both native builds.
7. [Build phases and troubleshooting](./docs/07-build-phases-and-troubleshooting.md) — chronological build phases, output locations, failure diagnosis, and validation.

The [documentation index](./docs/README.md) also contains a glossary and a short mental model. Coding agents integrating the SDK into an app should follow the [integration guide for agents](./docs/agent-integration-guide.md).

## Installation

It needs Expo SDK 54 or later and, on iOS, a deployment target of 15.1 or later: the same as Core. Tested with Expo 57 and React Native 0.86; it also builds in apps on Expo 54 and 55.

Both packages are on the public npm registry, so the app needs no `.npmrc` and no token. Install both:

```sh
npm install @lokal-dev/react-native-core@1.0.0-rc.8 @lokal-dev/react-native-payment@<version>
```

Payment's Kotlin libraries are built on one Core version: Core `1.0.0-rc.8`, for the source in this repo. A newer Core of the same line (`1.x`) works too. With an older Core, or one on another line, the build stops and names the version to use.

`<version>` is a release of `@lokal-dev/react-native-payment`. Until 1.0.0 is out the releases are candidates, and the newest is npm's `next`. `0.1.0-alpha.5` and earlier are another package: `@lokal-app/react-native-payment` on GitHub Packages, built on the old `@lokal-app/react-native-core`.

### Versions

| Payment | Built on Core |
|---|---|
| `1.0.0-rc.5` | `1.0.0-rc.7` (`@lokal-dev/react-native-core`, as is the row below) |
| `1.0.0-rc.1` to `1.0.0-rc.4` | `1.0.0-rc.5` |
| `0.1.0-alpha.5` (`@lokal-app/react-native-payment`, as are the rows below) | `0.1.0-alpha.4` (`@lokal-app/react-native-core`, as are the rows below) |
| `0.1.0-alpha.4` | `0.1.0-alpha.3` |
| `0.1.0-alpha.3` | `0.1.0-alpha.3` |
| `0.1.0-alpha.1` | `0.1.0-alpha.1` |

Two things matter for Expo 55 / React Native 0.83 on JDK 21. Both hold in Core `1.0.0-rc.8` and in the source here:

- Core's Android host plugin looks for the SDKs' modules in the Kotlin project (`:lokal-kmp`) only and configures no other project early, so a library whose build script waits for `:app`, such as `@notifee/react-native`, causes no circular evaluation.
- Neither bridge sets a Java target, so each compiles to whatever Expo's own module does. A bridge pinned to Java 17, next to an Expo module compiled to Java 21, fails with "Cannot inline bytecode built with JVM target 21 into bytecode that is being built with JVM target 17".

## Minimal consumer configuration

Both packages go in `app.json`'s plugins, Core first:

```json
{
  "expo": {
    "plugins": [
      "@lokal-dev/react-native-core",
      [
        "@lokal-dev/react-native-payment",
        {
          "gateways": ["razorpay_checkout", "juspay", "upi_intent"],
          "juspay": { "clientId": "your-client-id" }
        }
      ]
    ]
  }
}
```

The packages ship no Kotlin libraries. Core's plugin adds Lokal's Maven repository, `https://maven.getlokalapp.com`, to the app's Gradle repositories, on Android and for the iOS framework build. The app takes Payment's Kotlin libraries and its Gradle plugin from there, at the package's version. The libraries cover every gateway; `gateways` selects which ones are compiled into the app. The app needs no SDK source checkout and no Maven Local.

The app developer does not add `*-android` artifacts, Swift packages, Maven repositories, an AAR, or an XCFramework manually. Those are implementation details owned by Payment's Gradle plugins and Core's host.

## Public JavaScript entry point

```js
import { LokalPayment } from "@lokal-dev/react-native-payment";
import { LokalCore, LokalLogger } from "@lokal-dev/react-native-core";

const operationId = await LokalPayment.pay(backendOrder); // the create-order response, as received
const status = await LokalPayment.gatewayStatus();
const statusForBackend = await LokalPayment.gatewayStatusJson(); // the report, with the backend's keys
const apps = await LokalPayment.installedUpiApps();
const appsForBackend = await LokalPayment.installedUpiAppsJson(); // the apps, with the backend's keys

const subscription = LokalPayment.addListener((event) => {
  console.log(event);
});

// Logging is Core's: one logger for every Lokal SDK in the app.
const logger = LokalLogger.create();
logger.onInfo(({ message }) => console.info(message)); // "[LokalPaymentSDK] …"
LokalCore.setLogger(logger);
```

See [`index.d.ts`](./lokal-payment-expo-sdk/index.d.ts) for the complete typed API.

What the API guarantees, in short (the full contract is in [Bridge API, data, events, and logging](./docs/05-bridge-api-data-events-logging.md)):

- **One final event.** Every `pay()` that resolved gets exactly one of `success`, `pending`, `cancelled` or `failure`, unless the process died or no JS listener was subscribed. `ui_dismissed` is always followed immediately by that final event.
- **`pending` means ask the backend.** It covers a UPI app returning to the app, a payment UI destroyed mid-payment, and a gateway that reported nothing for 30 minutes.
- **Rejections are rare.** `pay()` rejects only with `invalid_payment_order`, and `juspayConfigure()` only with `gateway_not_included`, on both platforms; no event follows. A gateway that isn't included, or Juspay before `juspayConfigure()`, is a `failure` event instead.
- **Payments outlive JS.** A reload doesn't stop a payment, events sent with no listener are dropped, and after process death the result comes from the backend by `payment_order_id`. Start `pay()` from a user action, not from an effect.

## Generated files

`expo prebuild` creates native projects and the Kotlin project's state. These are outputs, not source:

| Location | Purpose |
|---|---|
| `expo-consumer/android/` | Generated Android application and Gradle wiring |
| `expo-consumer/ios/` | Generated Xcode project and CocoaPods integration |
| `expo-consumer/.lokal-kmp/` | The app's copy of the Kotlin project (`host/`), the iOS build's settings, the `LokalSdkKmp` XCFramework, and the generated Swift package |

`.lokal-kmp/` contains its own `.gitignore`, so Git ignores it without any change to the app's `.gitignore`.

## For SDK maintainers

### Juspay in the test app

Juspay's build step downloads its assets by client id, and the id isn't kept in this repo. `expo-consumer/app.config.js` takes it from the `JUSPAY_CLIENT_ID` environment variable when `expo prebuild` runs:

```bash
JUSPAY_CLIENT_ID=<your-client-id> npx expo prebuild
```

With no id, Juspay is left out of the build and the console shows it as "Not reported". Run prebuild again after changing it.

### Signing the test app on iOS

The test app carries no Apple team. To run it on a real iPhone, pick your own team under **Signing & Capabilities** in Xcode after `expo prebuild`. The simulator needs none.

### Testing a local SDK build

To try an unreleased Payment or Core build in an app, publish it with `./gradlew publishToMavenLocal` (Payment's from `kmp/sdk/`; Core's from its own repo) and set Core's `useMavenLocal` option:

```json
["@lokal-dev/react-native-core", { "useMavenLocal": true }]
```

Gradle then also reads Maven Local, ahead of Lokal's Maven repository and for Lokal's own groups only. A version in Maven Local is used in place of the same version on Lokal's Maven repository. So before building, publish the Payment build you mean to test, or delete its copy under `~/.m2/repository/com/lokalapps/sdk/payment`. Apps leave `useMavenLocal` out; it defaults to `false`.

To install the package itself from this repo, pack it and install the tarball:

```sh
# In kmp/sdk/: Payment's Kotlin libraries, at the version in gradle.properties
./gradlew publishToMavenLocal

# At react-native/, once: the packages the config plugin is built with
npm install

# In lokal-payment-expo-sdk/: builds the config plugin and packs. It runs no Gradle.
npm pack

# In the app
npm install @lokal-dev/react-native-core@1.0.0-rc.8
npm install /path/to/lokal-dev-react-native-payment-<version>.tgz
```

The tarball carries no Kotlin libraries, so the app needs `useMavenLocal: true` until that version is on Lokal's Maven repository.

### Releasing

Never reuse a published version. The package and the Kotlin SDK share one version: `version` in `kmp/sdk/gradle.properties`, `version` in `lokal-payment-expo-sdk/package.json`, and the pins of the test app and the Compose demo. `scripts/set-version.sh` writes them all, and a test holds the first two together.

The two are released together, by one command from the repository root: `scripts/release-payment.sh <version>`. It publishes the Kotlin libraries to Lokal's Maven repository and then the package to npm. [`CONTRIBUTING.md`](../CONTRIBUTING.md) has the rules for what the version may be.