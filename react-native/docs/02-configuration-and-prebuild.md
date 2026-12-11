# Configuration and Expo prebuild

## 1. What prebuild means

Expo prebuild converts `app.json` plus installed package metadata into native Android and iOS projects. Two Lokal config plugins participate: Core's, which owns the app's Kotlin project, and Payment's, which registers Payment with Core and, when asked, selects a StoreKit file in the iOS scheme. Neither handles payments and neither is called at application runtime.

```mermaid
sequenceDiagram
    actor Developer
    participant Expo as Expo prebuild
    participant Payment as withLokalPayment
    participant Core as Core's plugin
    participant Android as Generated Android project
    participant State as .lokal-kmp
    participant Xcode as Generated iOS project

    Developer->>Expo: npx expo prebuild
    Expo->>Payment: app config and plugin properties
    Payment->>Payment: validate gateways, juspay.clientId, storeKitConfiguration
    Payment->>Core: withLokalSdk(name, gradlePlugin, properties)
    Payment->>Xcode: optionally attach Products.storekit
    Core->>State: copy the Kotlin project, paste Payment's snippet
    Core->>Android: settings plugins, include :lokal-kmp, Maven repositories, core.host-android on :app, gradle.properties
    Core->>State: write gradle.properties, build the framework
    Core->>Xcode: add the Swift package and the scheme pre-action
    Core->>Expo: return updated config
```

## 2. Inputs

Payment's plugin accepts these properties:

| Property | Purpose | Example |
|---|---|---|
| `gateways` | Logical gateways included in native builds | `["razorpay_checkout", "juspay"]` |
| `juspay` | Juspay-specific build configuration, including client ID | `{ "clientId": "merchant-client" }` |
| `storeKitConfiguration` | Optional. A `.storekit` file, relative to the app root, selected in the iOS scheme for testing `native_iap` purchases from Xcode | `"./Products.storekit"` |

Repositories are not a Payment option. Core adds Lokal's Maven repository, `https://maven.getlokalapp.com`, to both platforms' builds (section 4), and Payment's Kotlin libraries and its Gradle plugin come from there.

Core's plugin also takes `useMavenLocal` (default `false`) and writes it as the Gradle property `lokalUseMavenLocal`, which every Lokal build reads, including Payment's plugin repositories below. It adds Maven Local ahead of Lokal's Maven repository, for Lokal's own groups only. It is for SDK developers testing an SDK build published on their computer; apps leave it out.

The plugin checks generic input structure: arrays, strings, and safe identifiers. It deliberately does not duplicate the KMP plugin's gateway enum or artifact table. If the KMP SDK does not expose a requested gateway, Payment's snippet fails the Kotlin project's configuration with the authoritative error, naming the known codes.

## 3. Plugin pipeline

The plugin lives in `lokal-payment-expo-sdk/plugin/src/`:

| File | Responsibility |
|---|---|
| [`withLokalPayment.ts`](../lokal-payment-expo-sdk/plugin/src/withLokalPayment.ts) | Entry point: reads the options, registers Payment with Core through `withLokalSdk`, then applies the StoreKit part |
| [`options.ts`](../lokal-payment-expo-sdk/plugin/src/options.ts) | Option readers, the native SDK version, the Gradle plugin ID and the property names |
| [`ios/withStoreKitConfiguration.ts`](../lokal-payment-expo-sdk/plugin/src/ios/withStoreKitConfiguration.ts) | Optional StoreKit test configuration |
| [`ios/projectName.ts`](../lokal-payment-expo-sdk/plugin/src/ios/projectName.ts) | Reads the Xcode project name Expo generated, for the scheme edit |

```mermaid
flowchart TD
    Start[Read plugin properties]
    Start --> Register[withLokalSdk: package name, plugin id, version, properties]
    Register --> StoreKit[withStoreKitConfiguration / withoutStoreKitConfiguration]
    StoreKit --> Done[Return Expo config]
```

`withLokalSdk` is Core's. It records Payment's package name, Gradle plugin and the properties below; Core's own mods, registered earlier because Core comes first in `app.json`, do the work when they run. If Core isn't listed before Payment, `withLokalSdk` fails with `add "@lokal-dev/react-native-core" before "@lokal-dev/react-native-payment" in app.json's plugins`.

## 4. What Payment registers with Core

```ts
withLokalSdk(config, {
  name: '@lokal-dev/react-native-payment',
  gradlePlugin: { id: 'com.lokalapps.sdk.payment.settings', version: '<lokalPaymentSdk.nativeVersion>' },
  properties: { lokalGateways, juspayClientId },
});
```

| Property | Value | Read by |
|---|---|---|
| `lokalGateways` | The gateway codes, comma-separated | `kmp/lokal-sdk.gradle.kts`, to set `LokalPaymentSdkExtension.gateways` and pick each optional bridge's variant |
| `juspayClientId` | `juspay.clientId`, when set | Juspay's host contributors, on both platforms |

Everything else Core finds from the package name. Payment's Kotlin libraries and Gradle plugins (group `com.lokalapps.sdk.payment`) are on Lokal's Maven repository at `nativeVersion`; the package ships none. Core adds that repository to the app's plugin and project repositories on Android and to the Kotlin project's repositories for the iOS build. `lokalMavenRepositories` lists the `maven/` folders of SDK packages that ship one, and is empty here. The package's folder itself reaches `kmp/lokal-sdk.gradle.kts` as `sdkPackageDir`, the first line of the `run { }` Core pastes it into, which is how the snippet finds `kmp/optional-bridges/` (the Kotlin project is the app's copy of Core's, not this package).

Core writes the properties, with its own `lokalCoreVersion`, `lokalUseMavenLocal` and `lokalMavenRepositories`, to `android/gradle.properties` and `.lokal-kmp/gradle.properties`, and pastes `kmp/lokal-sdk.gradle.kts` into `.lokal-kmp/host/build.gradle.kts` after the line that applies Core's host plugin (imports at the top, the rest inside a `run { }`). Payment's Gradle plugin is a settings plugin: Core names it in the settings (section 6), never applies it to a project. Its version comes from `lokalPaymentSdk.nativeVersion` in the package's `package.json`.

## 5. Keeping generated state out of Git

Core writes `.lokal-kmp/.gitignore` containing `*`, so the folder ignores itself, the same way tools such as pytest and mypy keep their cache folders out of Git. The app's own `.gitignore` is not modified.

This folder contains absolute local paths, incremental build output, an XCFramework, generated SwiftPM files, and scripts. It belongs to the consumer build, but it should not be committed.

## 6. Android mutations

Payment edits none of the app's Gradle files. Everything comes from Core, driven by what Payment passed to `withLokalSdk`:

### `settings.gradle`

1. Core adds repositories to `pluginManagement`, where Expo's template leaves Gradle's default: Maven Local for Lokal's groups when `lokalUseMavenLocal` is `true`, Lokal's Maven repository, then the plugin portal, Google and Maven Central.
2. Core names its settings plugin and each SDK's in the `plugins { }` block: `com.lokalapps.sdk.core.settings` and `com.lokalapps.sdk.payment.settings`, versioned with the packages' native versions. That line puts Payment's jar on the settings classpath; Core's settings plugin runs Payment's settings contributors there (Juspay's Maven repository, and Juspay's Gradle plugin onto the root project's buildscript classpath, which every project inherits).
3. Core forwards the Maven repositories a settings contributor adds into every project, because React Native's template declares repositories per project, which makes Gradle ignore `dependencyResolutionManagement`.

### `app/build.gradle`

```groovy
plugins {
  id "com.lokalapps.sdk.core.host-android" version "1.0.0-rc.4"
}
```

Core's Android host plugin, which Core writes for every app. It finds Payment's Android adapter on the settings classpath and runs the Juspay contributor on `:app` only when the app ships the Juspay gateway.

### `gradle.properties`

Written by Core: its own settings, then Payment's two properties, then the list of the properties SDKs set (so the next prebuild can remove one Payment stops setting):

```properties
lokalCoreVersion=1.0.0-rc.4
lokalUseMavenLocal=false
lokalMavenRepositories=
lokalCorePermissions=
lokalSdkProjects=:lokal-kmp
lokal.core.apiCheck=fail
lokalApiCheckFromAppJson=true
lokalGateways=razorpay_checkout,juspay
juspayClientId=merchant-client
lokalSdkPropertyKeys=lokalGateways,juspayClientId
```

These properties are build inputs shared by the Kotlin project and the final Android app plugin. They are configuration, not runtime state.

### Root `build.gradle`

Payment doesn't edit it. Core adds Maven Local, when `useMavenLocal` is `true`, and Lokal's Maven repository to its `allprojects` repositories, so every project resolves Lokal's libraries from there.

## 7. iOS generated state

Core writes `.lokal-kmp/gradle.properties` with the same Payment properties plus its own:

```properties
lokalConsumerRoot=/absolute/path/to/consumer
lokalIosProjectName=RNLokalPayment
lokalCoreVersion=1.0.0-rc.4
lokalUseMavenLocal=false
lokalMavenRepositories=
lokalCorePermissions=
lokal.core.apiCheck=fail
lokalApiCheckFromAppJson=true
lokalGateways=razorpay_checkout,juspay
juspayClientId=merchant-client
```

The project name is the one Expo assigned to the generated Xcode project. The root path and project name identify the generated `Info.plist`, `.xcodeproj`, resource destinations, and build-output directory for Core's host plugin and for Payment's gateway contributors (Juspay patches the plist and writes `MerchantConfig.json` next to the project).

Core then builds the Debug framework once and connects the generated Swift package and the scheme pre-action. Payment's plugin does none of this.

### Local StoreKit testing (optional)

Apps that use `native_iap` can set `storeKitConfiguration` to test purchases without App Store Connect products. It is off by default. The option is implemented in its own plugin, [`plugin/src/ios/withStoreKitConfiguration.ts`](../lokal-payment-expo-sdk/plugin/src/ios/withStoreKitConfiguration.ts), which `withLokalPayment` applies when the option is set.

Apple enables StoreKit testing by selecting a configuration file in the scheme's Run action. The plugin:

- checks the path ends in `.storekit` and exists;
- adds the app's own file to the Xcode project navigator, without adding it to any target, because Xcode shows the scheme's selection as missing (red) for a file outside the project;
- writes a `StoreKitConfigurationFileReference` into the generated shared scheme, with the path relative to the folder containing the `.xcscheme`.

The file is not copied into `ios/` and never ships in a build. When the option is removed, the next prebuild also clears the scheme's StoreKit selection, even without `--clean`; the navigator entry stays until a clean prebuild, and has no effect.

Core's host plugin adds its pre-action by editing the scheme text in place, so the StoreKit selection survives whichever of the two edits runs first.

Xcode applies the scheme's StoreKit configuration only when the app is run from Xcode. `expo run:ios` does not use it, so open `ios/<App>.xcworkspace` after prebuild and run from there.

The plugin source is TypeScript, in `plugin/src/`; `app.plugin.js` only loads the compiled entry. `npm run build:plugin` compiles it to `plugin/build/`, which is not committed. The package's `prepare` and `prepack` scripts run that build, so it happens on `npm install` in this workspace and before `npm pack` or `npm publish`; the published package includes `plugin/build/`. `npm test` builds it first as well.

The Swift Expo module itself is not inserted into Xcode manually. Its podspec and Expo autolinking own that integration.

## 8. Repeatability and clean prebuild

Every mutation uses managed markers or replaces a known generated file. Repeating prebuild should therefore:

- keep one settings plugin application and one app plugin application;
- rewrite current gateway properties instead of accumulating values (Core removes a property Payment stops setting);
- keep `.lokal-kmp/` out of Git through its own `.gitignore`;
- preserve the consumer's generated Xcode project name;
- regenerate disposable `.lokal-kmp` state.

`expo prebuild --clean` removes and regenerates native projects. Normal application launches do not require a prebuild unless native configuration or native dependencies changed.
