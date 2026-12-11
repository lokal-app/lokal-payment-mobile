# Gateways and dependency selection

## 1. One logical selection

The consumer supplies gateway wire names once:

```json
{
  "gateways": [
    "razorpay_checkout",
    "razorpay_custom_ui",
    "upi_intent",
    "juspay",
    "web_checkout",
    "native_iap"
  ]
}
```

```mermaid
flowchart TD
    Config[Expo gateway strings]
    Config --> Register[withLokalSdk: lokalGateways property]
    Register --> AndroidProps[android/gradle.properties]
    Register --> IOSProps[.lokal-kmp/gradle.properties]
    AndroidProps --> Host[The app's Kotlin project]
    IOSProps --> Host
    Host --> Snippet[kmp/lokal-sdk.gradle.kts: LokalPaymentSdkExtension.gateways]
    Snippet --> Plugin[Payment Gradle plugin through Core's host plugin]
    Plugin --> AndroidDeps[Android variants and contributors]
    Plugin --> AppleDeps[Framework exports and Apple contributors]
```

The same configuration drives both platforms; it does not mean both platforms necessarily support every gateway.

## 2. Where validation belongs

Validation is layered:

1. Payment's Expo plugin validates transport syntax: `gateways` must be an array of nonblank strings and identifiers must be safe.
2. `kmp/lokal-sdk.gradle.kts` converts each code with the published `LokalGateway` enum and fails the build naming the known codes otherwise.
3. Payment's Gradle plugin selects the corresponding module and native contributions.
4. At runtime, the platform registration reports whether that compiled gateway is actually available.

The React Native package deliberately does not contain a copied gateway enum table. Adding or renaming a published gateway should be authoritative in the KMP SDK. An unsupported value fails the build instead of silently producing a partial application.

## 3. Current platform matrix

| Gateway code | Android | iOS | Important native integration |
|---|---|---|---|
| `razorpay_checkout` | Supported | Supported | Android vendor dependency; iOS Razorpay Swift package |
| `razorpay_custom_ui` | Supported | Reported unavailable | Android custom UI SDK; iOS unavailable registration |
| `upi_intent` | Supported | Supported | Platform UPI/application discovery and launch behavior |
| `juspay` | Supported | Supported | Juspay's own Maven repository and Gradle plugin on Android; iOS HyperSDK, resources, and prebuild step |
| `web_checkout` | Supported | Supported | Platform web checkout implementation |
| `native_iap` | Reported unavailable | Supported | iOS generated `NativeIapBridge` source target and StoreKit |

“Reported unavailable” is preferable to removing the logical gateway from the model: a shared order/configuration can still be understood, and `gatewayStatus()` explains the platform limitation.

## 4. What Payment's Gradle plugin contributes

The app's Kotlin project applies Core's host plugin only. Payment's plugin is a settings plugin: Core names it in the settings (`android/settings.gradle`, and the Kotlin project's own `settings.gradle.kts` for the iOS build), and Core's host plugin finds Payment's adapter on that classpath:

```kotlin
id("com.lokalapps.sdk.payment.settings") version "<lokalPaymentSdk.nativeVersion>"
```

Payment's snippet assigns the selected `LokalGateway` values to `LokalPaymentSdkExtension.gateways`. The plugin owns:

- the SDK group and version;
- logical gateway-to-artifact mapping;
- `:shared`, the selected gateway modules and Core's runtime, declared as API dependencies exported to the Apple framework, so Swift reaches them by name;
- Apple package/resource/prebuild contributions, handed to Core's host plugin, which writes the Swift package and patches the Xcode project;
- metadata used by Android settings and final-app plugins.

Nothing in the Kotlin project or the React Native package reconstructs coordinates such as `com.lokalapps.sdk.payment:<artifact>:<version>`. Artifact renames remain isolated inside the KMP plugin.

## 5. Android selection

```mermaid
sequenceDiagram
    participant Host as :lokal-kmp
    participant KMP as Payment Gradle plugin
    participant Gradle
    participant App as :app (core.host-android)
    participant Vendor

    Host->>KMP: gateways = selectedGateways
    KMP->>Gradle: add shared and gateway dependencies
    Gradle->>Gradle: select Android variants
    App->>App: discover gateway contributors
    App->>Vendor: apply required final-app plugin/config
    Gradle->>Vendor: resolve and package dependencies
```

The appearance of a `-android` module in Gradle resolution means KMP selected the Android publication. It does not leak into the consumer's Expo configuration.

## 6. iOS selection

```mermaid
sequenceDiagram
    participant Host as Kotlin project (iOS build)
    participant KMP as Payment Gradle plugin
    participant Core as Core host plugin
    participant XCF as LokalSdkKmp.xcframework
    participant SPM as Generated Swift package
    participant Xcode

    Host->>KMP: gateways = selectedGateways
    KMP->>Core: exported modules and Apple contributions
    Core->>XCF: compile device and simulator frameworks
    Core->>SPM: add selected packages, source targets, resources, scripts
    Xcode->>SPM: resolve local umbrella product
    Xcode->>XCF: link KMP binary through umbrella
```

The XCFramework exports the shared KMP API. Gateway contributors ensure vendor symbols and resources are present in the final app without forcing the CocoaPod bridge to understand each gateway.

## 7. Optional Juspay bridge

`juspayConfigure()` references an API that exists only when the Juspay artifact is compiled. Directly importing that class in unconditional source would make no-Juspay builds fail compilation.

Payment's snippet selects one source directory by gateway presence and adds it to the Kotlin project's `commonMain`, locating it through `sdkPackageDir`, the package folder Core gives the snippet, since the project is the app's copy of Core's host, not this package:

```text
lokal-payment-expo-sdk/kmp/optional-bridges/juspay/
├── available/JuspayBridgeSupport.kt
└── unavailable/JuspayBridgeSupport.kt
```

Both variants expose the same stable bridge function, `bridgeConfigureJuspay(initPayloadJson, tenantId)`. The available version imports and calls `JuspaySdk`; the unavailable version throws a clear `gateway_not_included` error. This is compile-time selection—not reflection—and preserves dead-code/dependency isolation. Written once in `commonMain`, the function serves both platforms; the Kotlin and Swift facades call it and need no conditional source of their own.

`kmp/optional-bridges/README.md` states the rule for the next one: a folder with both variants, and one line in `kmp/lokal-sdk.gradle.kts`.

## 8. Adding a new gateway

The intended change sequence is:

1. Add the logical gateway and artifact mapping to the KMP SDK plugin.
2. Implement/register its KMP gateway module on supported platforms and an unavailable registration where appropriate.
3. Add Android settings/final-app contributors only if the vendor requires them.
4. Add iOS Swift package, framework, resource, or prebuild contributions only if required.
5. Publish the KMP SDK/plugin version and update `lokalPaymentSdk.nativeVersion` in the Expo package.
6. Add an optional bridge only for a separate optional API like `JuspaySdk.configure`: a folder under `kmp/optional-bridges/<gateway>/` with `available` and `unavailable` variants, one `kotlin.srcDir(optionalBridgeDir(LokalGateway.<GATEWAY>))` line in `kmp/lokal-sdk.gradle.kts`, and a facade in each native module. Normal payment behavior needs no per-gateway RN bridge code.
7. Test no gateway, the new gateway alone, and combinations with existing gateways on both platforms.

The Expo config plugin should normally require no new gateway-specific mapping.
