# Build phases and troubleshooting

## 1. Complete end-to-end lifecycle

```mermaid
flowchart TD
    Install[Install Core and Payment from npm] --> Configure[Configure both plugins in app.json, Core first]
    Configure --> Prebuild[Run Expo prebuild]
    Prebuild --> Native{Build platform}
    Native -->|Android| Gradle[Evaluate settings and projects]
    Gradle --> ResolveA[Resolve KMP and vendor Android variants]
    ResolveA --> PackageA[Compile and package APK or AAB]
    Native -->|iOS| Host[Core builds the Kotlin project]
    Host --> XCF[Build and stage LokalSdkKmp.xcframework]
    Host --> PackageS[Generate Swift package and prebuild scripts]
    XCF --> Xcode[Xcode resolves pods and SwiftPM]
    PackageS --> Xcode
    Xcode --> PackageI[Compile and sign iOS app]
    PackageA --> Launch[Launch app]
    PackageI --> Launch
    Launch --> Runtime[JS to native to KMP to gateway]
```

## 2. Phase A — package installation

**When:** npm installs the packages from the public npm registry.

**What becomes available from Payment's package:**

- `index.js` and `index.d.ts`;
- Expo autolinking metadata;
- Android and iOS bridge sources;
- the Expo config plugin;
- `kmp/lokal-sdk.gradle.kts` and `kmp/optional-bridges/`.

The package ships no Kotlin libraries. The builds take them, and Payment's Gradle plugin, from Lokal's Maven repository, at the package's `lokalPaymentSdk.nativeVersion`.

**From Core's package:** the Kotlin project template, Core's config plugin and the logger module.

No APK, XCFramework, or native consumer project is created yet.

## 3. Phase B — Expo configuration evaluation

**When:** Expo reads the application config, especially during prebuild.

**What happens:**

1. `app.plugin.js` loads `withLokalPayment`.
2. The plugin reads gateways, Juspay config and optional StoreKit configuration.
3. Generic property validation runs.
4. `withLokalSdk` registers Payment with Core's plugin, which must already be listed in `app.json`.
5. Platform mods are registered.

Failure here should identify malformed consumer configuration before native tools run.

## 4. Phase C — Expo prebuild

**When:** `expo prebuild`, `expo prebuild --clean`, or an Expo workflow that regenerates native projects.

**Android result:**

- by Payment: nothing; it registers with Core and ships its snippet;
- by Core: plugin repositories in `pluginManagement`, the settings `plugins { }` block naming `core.settings` and `payment.settings`, repository forwarding, `core.host-android` in `app/build.gradle`, `:lokal-kmp` included from `../.lokal-kmp/host`, Lokal's Maven repository in the plugin repositories and in the root `build.gradle`'s `allprojects` repositories, and `gradle.properties` with `lokalCoreVersion`, `lokalUseMavenLocal`, `lokalMavenRepositories`, `lokalGateways` and `juspayClientId`.

**iOS result:**

- by Core: `.lokal-kmp/host` copied with Payment's snippet pasted in, `.lokal-kmp/gradle.properties` written (including `lokalMavenRepositories`), the Debug XCFramework built, the Swift package and scripts generated, the package and one pre-action connected to the generated scheme;
- by Payment: optional `Products.storekit` attached;
- pod/autolinking remains responsible for the Swift bridge sources.

Prebuild changes native project structure. It is not needed for a JavaScript-only change and does not execute on every app launch.

## 5. Phase D — Android native build

**When:** `expo run:android`, Android Studio build, or Gradle assemble/bundle task.

```mermaid
sequenceDiagram
    participant Settings as settings.gradle
    participant Host as :lokal-kmp
    participant App as :app
    participant Gradle

    Settings->>Gradle: resolve/apply Payment's settings plugin
    Settings->>Host: include the app's Kotlin project
    Host->>Gradle: Core's host plugin, Payment's adapter, Payment's snippet
    Host->>Gradle: select shared, gateway and bridge sources
    App->>Gradle: apply Core's Android host plugin
    Gradle->>Gradle: resolve repositories and vendor artifacts
    Gradle->>Host: compile KMP Android target
    Gradle->>App: compile bridges, merge and package
```

Configuration failures occur before compilation; dependency failures occur during resolution; Kotlin/Java errors occur during compilation; manifest/resource/native-library conflicts occur during packaging.

## 6. Phase E — iOS native build

**When:** Xcode build, `xcodebuild`, or Expo iOS run.

```mermaid
sequenceDiagram
    participant Xcode
    participant Pre as Scheme pre-action
    participant Gradle as Kotlin project (iOS build)
    participant State as .lokal-kmp
    participant Build as Xcode compile/link

    Xcode->>Pre: begin active Debug or Release build
    Pre->>Gradle: build matching XCFramework
    Gradle->>State: stage current XCFramework and integration files
    Pre->>Pre: execute selected gateway build steps
    Xcode->>Build: compile Swift pod bridges
    Build->>State: import and link LokalSdkKmp through the umbrella
    Build-->>Xcode: signed app product
```

Swift package resolution failures, missing slices, duplicate symbols, resource failures, and code-signing failures belong to different parts of this phase. Check the first failing build step rather than the last linker summary.

## 7. Phase F — runtime

**When:** the installed app starts.

1. Native gateway modules register available/unavailable implementations.
2. React Native loads the JS bundle.
3. Expo resolves `LokalPayment` and Core's modules through autolinking.
4. JS sets Core's logger and subscribes to payment events.
5. Calls cross JS → native record adapter → KMP SDK → selected gateway.
6. Gateway UI/results return KMP → native record adapter → Expo event → JS; log lines return KMP → Core's `Log` → Core's module → JS.

A failure before the JS bundle loads is not a payment bridge failure. A rejected payment Promise is not a native build failure. Keeping phases separate narrows diagnosis quickly.

## 8. What clean removes and what regenerates

| Action | Native projects | `.lokal-kmp` | Gradle/Xcode outputs |
|---|---|---|---|
| Normal app relaunch | Unchanged | Unchanged | Reuses installed build |
| Normal native rebuild | Unchanged | Updated incrementally on iOS | Updated incrementally |
| Expo prebuild | Patched/idempotently updated | Host re-copied, properties rewritten | May bootstrap iOS output |
| Expo prebuild `--clean` | Deleted and regenerated | Regenerated by Core's plugin | Native intermediates may rebuild |
| Manual Gradle/Xcode clean | Project remains | Some build output removed/rebuilt | Platform intermediates cleaned |

The project is not expected to require clean prebuild before every launch. Use clean regeneration after changing native plugin configuration, gateway selection, native package contents, or when generated native state is demonstrably stale. After upgrading either package, prebuild again: the generated files name the installed versions.

## 9. Artifact lookup

| Question | Inspect |
|---|---|
| Which gateways were selected? | `lokalGateways` in `android/gradle.properties` and `.lokal-kmp/gradle.properties` |
| Was the Kotlin project included on Android? | `android/settings.gradle` (`include ':lokal-kmp'`) |
| Did Payment's snippet reach the project? | `.lokal-kmp/host/build.gradle.kts` (the `run { }` headed `// @lokal-dev/react-native-payment: kmp/lokal-sdk.gradle.kts`) |
| Was Payment named in settings? | `android/settings.gradle` and `.lokal-kmp/host/settings.gradle.kts` (`id("com.lokalapps.sdk.payment.settings")`) |
| Did the final app apply Core's Android host plugin? | `android/app/build.gradle` (`com.lokalapps.sdk.core.host-android`) |
| Where does Gradle look for Lokal's libraries? | The repositories Core writes in `android/settings.gradle` and the root `build.gradle`: Lokal's Maven repository, and Maven Local ahead of it when `lokalUseMavenLocal` is `true` |
| Which dependencies reached Android runtime? | Gradle `:app:dependencies` / `dependencyInsight` |
| Which iOS project is targeted? | `.lokal-kmp/gradle.properties` |
| Where is the current Apple binary? | `.lokal-kmp/build/XCFrameworks/current/LokalSdkKmp.xcframework` |
| Which Apple vendor products are linked? | `.lokal-kmp/build/lokal/LokalSdkUmbrella/Package.swift` |
| Which iOS prebuild actions run? | `.lokal-kmp/build/lokal/LokalSdkUmbrella/prebuild.d/` and the generated shared scheme's "Lokal SDK build tools prebuild" pre-action |
| Is the native bridge autolinked? | Expo modules provider/Pods generated integration |

## 10. Symptom-driven troubleshooting

### Prebuild says to add `@lokal-dev/react-native-core` before this package

`app.json` lists Payment's plugin before Core's, or not Core's at all. Core must come first, since it owns the Kotlin project Payment registers with.

### Native module cannot be found

Check that the package is installed, `expo-module.config.json` is included, pods/Gradle autolinking ran, and the app was rebuilt after installation. Reloading JS cannot add a missing native module to an already installed binary.

### Gateway is unavailable

Call `gatewayStatus()` first. Confirm the gateway is in generated properties, its native module reached the dependency graph, and its runtime initializer/eager registration ran. A compiled unsupported-platform module may intentionally report unavailable.

### Android: `project ':lokal-kmp' is missing`

Core's plugin isn't in `app.json`, or prebuild didn't run after adding it. This is Core's include, not Payment's.

### Android cannot resolve a vendor artifact

Inspect the SDK settings plugin application and repository forwarding before adding URLs manually. For Juspay, the KMP settings contributor is the source of its Maven URL.

### `npm install` fails with 404 for `@lokal-dev/react-native-payment`

Both packages are on the public npm registry. A 404 means that version isn't published, or an `.npmrc` routes the `@lokal-dev` scope to another registry.

### Gradle: `Could not find com.lokalapps.…`

Lokal's libraries and Gradle plugins come from Lokal's Maven repository, `https://maven.getlokalapp.com`: `com.lokalapps.sdk.core` at the installed Core's version, `com.lokalapps.sdk.payment` at Payment's `lokalPaymentSdk.nativeVersion`. Check that the build machine can reach it, and that the version in the error is the one the installed package names. A missing Core version means the installed Core isn't the one Payment was built against; install the matching versions. For an SDK build published on this computer, set Core's `useMavenLocal: true`. Prebuild again after reinstalling.

### Android plugin or Kotlin incompatibility

In Android mode, the Kotlin project participates in the Expo root build and therefore shares its toolchain. Building an independent AAR could isolate compilation, but would also require publishing/packaging correct Gradle metadata and vendor dependencies; this project chooses direct project integration, as Core does.

### iOS says `No such module LokalSdkKmp`

Confirm the current XCFramework exists for the active architecture and that the pod target's framework search path points to its slice. Then verify the scheme pre-action ran before Swift compilation.

### iOS duplicate symbols

Ensure the XCFramework is linked only by the generated Swift package. The bridge pods should provide compile-time search paths, not vendor the same static framework.

### iOS works on simulator but not device

Confirm `ios-arm64` exists, the app is signed for the physical device, vendor frameworks contain device slices, and the device build staged the Release/Debug framework matching the Xcode configuration.

### `pod install` fails with "Unicode Normalization not appropriate for ASCII-8BIT"

CocoaPods on Ruby 3.4 needs a UTF-8 locale. Export `LANG=en_US.UTF-8` and prebuild again; Core's README lists this and the other host-level symptoms.

### Payment Promise resolves but no final result appears

The Promise returns the operation ID. Confirm an `onPaymentEvent` listener was active and correlate events by `operationId`. The KMP SDK is responsible for synthesizing a terminal failure if a gateway flow violates its contract and closes without any `PaymentResult`.

### `Cannot create devtools websocket connections in embedded environments`

This is a React Native development-runtime/devtools issue, not KMP gateway communication. Use a properly configured development server or install an embedded-bundle Release build when Metro must not be used.

## 11. Change and validation checklist

For any bridge/build change, validate the smallest affected layer first:

1. Run Expo plugin unit tests: `npm test` in `lokal-payment-expo-sdk` (`plugin/withLokalPayment.test.js`, `plugin/withStoreKitConfiguration.test.js`).
2. Run clean prebuild from the app folder and confirm a second prebuild is idempotent. Never run prebuild from the package folder: Expo would treat the package as the app and overwrite its `android/` and `ios/`.
3. Build Android Debug and Release when Gradle/bridge code changed.
4. Build iOS simulator and physical-device/Release variants when the snippet, Swift, podspec, gateway contributions, or gateway selection changed.
5. Test no gateway, one gateway, and multiple gateway combinations for dependency isolation changes.
6. At runtime verify `gatewayStatus()`, `installedUpiApps()`, payment operation IDs/events, `[LokalPaymentSDK]` lines through Core's logger, and optional gateway configuration.
7. Confirm generated `.lokal-kmp/` remains ignored and no absolute consumer paths are committed.

To build the test app against an SDK change before it is released, publish the SDK to Maven Local and set Core's `useMavenLocal: true`, as the test app does. Maven Local is read ahead of Lokal's Maven repository, so a copy there is used in place of the same version on the repository: publish the build you mean to test, or delete the stale copy, before building. The README's maintainer section covers this and releasing.

## 12. Current toolchain boundary

The Kotlin project's toolchain is Core's: on iOS, Kotlin 2.4.10 (the SDKs' producer Kotlin, since a Kotlin/Native compiler can't read klibs from a newer one) and SKIE; on Android, the consumer Expo/React Native root toolchain. Core's README is the source for the versions. Treat version changes as integration changes: compile both platforms and validate runtime registration/events rather than assuming source compatibility guarantees binary integration.
