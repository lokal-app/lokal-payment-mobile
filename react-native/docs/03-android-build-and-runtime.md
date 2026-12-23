# Android build and runtime

## 1. The key decision: consume the Kotlin project as a Gradle project

The consumer does not reference `razorpay-checkout-android`, `juspay-android`, or a copied AAR. Core's prebuild includes the app's Kotlin project as a Gradle subproject, and Payment's Expo module reaches it through Core's:

```text
:app
├── :lokal-kmp                   (the app's Kotlin project at .lokal-kmp/host; Payment's modules and bridges compile here)
├── :lokal-dev-react-native-core     (Core's autolinked Expo module; api project(':lokal-kmp'))
└── :lokal-dev-react-native-payment  (this package's autolinked Expo module; implementation project(':lokal-dev-react-native-core'))
```

```mermaid
flowchart LR
    App[Expo :app] --> Bridge[Payment Expo module]
    Bridge --> CoreModule[:lokal-dev-react-native-core]
    CoreModule --> Host[:lokal-kmp]
    Host --> Plugin[Payment Gradle plugin]
    Plugin --> Shared[shared Android variant]
    Plugin --> Selected[Selected gateway Android variants]
    Selected --> Vendor[Vendor Android SDKs]
```

This provides two benefits:

- Gradle retains variant-aware dependency metadata and resolves Android counterparts automatically.
- Artifact names and versions stay inside the published Lokal KMP plugin instead of being repeated in the React Native package.

Since `:lokal-kmp` is one project for every Lokal SDK, an app with Payment and another Lokal SDK compiles both into it, with one copy of Core.

## 2. Why published artifacts may end in `-android`

A KMP module is one logical dependency but publishes platform variants. An Android-specific publication such as `juspay-android` is the compiled Android counterpart selected by Gradle. Its suffix is a publishing implementation detail, not an API the React Native app developer should configure.

The flow is:

```mermaid
flowchart LR
    Logical[Logical gateway: JUSPAY] --> KMPPlugin[KMP plugin mapping]
    KMPPlugin --> Module[KMP gateway module]
    Module --> Variant[Android publication variant]
    Variant --> APK[Final app classpath]
```

## 3. Android build phases

| Phase | What happens | Main owner |
|---|---|---|
| Settings evaluation | Resolves Core's and Payment's settings plugins; Core's runs Payment's settings contributors (Juspay's repository, Juspay's plugin onto the root project's buildscript classpath), includes `:lokal-kmp`, forwards contributed repositories to every project | Generated `settings.gradle` (all written by Core) |
| Project configuration | `:lokal-kmp` applies Core's host plugin, which finds Payment's adapter and nests `payment { }`; Payment's snippet reads `lokalGateways` into it; `:app` applies `core.host-android`, which finds Payment's Android adapter | Gradle plugins |
| Dependency resolution | Payment's adapter selects shared and gateway Android variants through Core's host plugin; Gradle resolves vendor transitive dependencies | Gradle/KMP plugin |
| Kotlin compilation | Compiles the Kotlin project's Android target, including the selected optional bridges, and the Kotlin Expo bridge | Kotlin and Android Gradle plugins |
| Android packaging | Merges manifests/resources/classes/native libraries into APK or AAB | Android Gradle plugin |
| Installation/runtime | Android starts the application, initializes gateway registrations, then React Native calls the bridge | Android and application runtime |

The Kotlin project uses the Expo root's Android/Kotlin toolchain in this mode. Its own `settings.gradle.kts` is only for the iOS build. Generated output is redirected under `android/build/lokal-kmp` to keep the installed npm packages immutable.

## 4. Final-app Android plugin

The Kotlin project supplies dependencies, but some vendor SDKs require configuration on the final application module. The generated `:app` therefore applies Core's `com.lokalapps.sdk.core.host-android`, which Core writes for every app. It finds Payment's Android adapter on the settings classpath.

```mermaid
flowchart TD
    Umbrella[core.host-android on :app] --> Scan[Inspect selected/transitive SDK modules]
    Scan --> J[Juspay contributor]
    Scan --> U[Other gateways: no app-module contributor]
    J --> JP[Apply hypersdk.plugin and client configuration]
```

For Juspay, a settings contributor in Payment's plugin jar, run by Core's settings plugin, adds its Maven repository. The final-app contributor applies `hypersdk.plugin` and configures the client ID from the `juspayClientId` property. The Expo plugin only transports the gateway list and the client ID as properties; it should not know Juspay's Maven URL or recreate the contributor. Neither step needs an Android config plugin in Payment's package: Core's settings plugin and Core's Android host plugin run them.

## 5. Gateway registration at app startup

Selected Android gateway modules register with the shared KMP registry through AndroidX App Startup.

```mermaid
sequenceDiagram
    participant Android
    participant Startup as AndroidX Startup
    participant Initializer as Selected gateway initializer
    participant Registry as KMP gateway registry
    participant RN as React Native UI

    Android->>Startup: Create application
    Startup->>Initializer: initialize(context)
    Initializer->>Registry: register gateway factory
    Android->>RN: Start React Native activity
    RN->>Registry: Later request payment gateway
```

Therefore a gateway can be compiled but still appear unavailable if its startup initializer or platform requirements fail. `gatewayStatus()` exposes that distinction.

## 6. JavaScript call to KMP

```mermaid
sequenceDiagram
    actor User
    participant JS as React Native JavaScript
    participant Expo as LokalPaymentModule.kt
    participant SDK as LokalPaymentSdk
    participant Gateway as Registered gateway

    User->>JS: Tap Pay
    JS->>JS: JSON.stringify(backend order object)
    JS->>Expo: pay(order JSON text)
    Expo->>SDK: pay(orderJson)
    SDK->>SDK: validate envelope
    SDK->>Gateway: start payment flow
    SDK-->>Expo: operationId
    Expo-->>JS: Resolve Promise(operationId)
    Note over SDK,JS: Payment outcome arrives separately through onPaymentEvent
```

The bridge uses Expo `Record` classes for stable structured fields. Backend JSON going in (the order, the Juspay init payload) crosses as JSON text: the package's JS wrapper stringifies the object and the canonical KMP parser reads and validates it. Expo's own converter can't take a `null` nested inside an object, and text keeps the payload exactly as the backend sent it. Dynamic values coming out (event `metadata`, `gatewayData`, `resultBody`) are converted by Core's `toBridgeMap()` from `@lokal-dev/react-native-core`. The bridge does not maintain a second payment-domain parser.

Going out, Core's numeric conversion protects JSON semantics: integral values remain integral and floating values remain numbers.

## 7. Events from KMP to JavaScript

[`LokalPaymentModule.kt`](../lokal-payment-expo-sdk/android/src/main/java/com/lokalapps/sdk/payment/reactnative/LokalPaymentModule.kt) starts collecting only while JavaScript observes `onPaymentEvent`.

```mermaid
sequenceDiagram
    participant JS
    participant Expo as Android Expo module
    participant Job as Coroutine collector
    participant Flow as KMP paymentEvents SharedFlow

    JS->>Expo: addListener(onPaymentEvent)
    Expo->>Job: launch
    Job->>Flow: collect
    Flow-->>Job: LokalPaymentEvent
    Job->>Expo: convert to Expo Record
    Expo-->>JS: emit onPaymentEvent
    JS->>Expo: subscription.remove()
    Expo->>Job: cancel when observation stops
```

The event carries `operationId`, `paymentOrderId`, gateway code, optional metadata, and a discriminated gateway event. Result events—success, failure, cancelled, and pending—terminate the KMP client operation flow.

## 8. Other calls

- `gatewayStatus()` directly calls the KMP status API and maps the report to records.
- `installedUpiApps()` calls the KMP platform implementation and maps each `UpiApp`.
- `gatewayStatusJson()` and `installedUpiAppsJson()` return the KMP API's own JSON text (`toJson()`, `toJsonArray()`), which the package's JavaScript parses. Nothing is mapped.
- `upiAppIcon()` makes a `UpiApp` from the entry JS sent and returns the KMP API's `UpiApp.iconFileUri()`: the `file://` URI of a PNG the SDK writes under the cache directory's `lokal-payment/upi-icons/`. The SDK gives `null` for a package that isn't an installed UPI app.
- `juspayConfigure()` calls the compile-selected optional bridge, `bridgeConfigureJuspay`. If Juspay was not selected, the bridge's `unavailable` variant throws and the facade rejects with `gateway_not_included`, without linking the optional artifact.

Logging has no call here: Payment writes to Core's `Log`, and the app sets the logger through `@lokal-dev/react-native-core`.

## 9. Where Android outputs are found

| Output | Typical location |
|---|---|
| Kotlin project intermediate outputs | `expo-consumer/android/build/lokal-kmp/` |
| Expo bridge AAR intermediate | `lokal-payment-expo-sdk/android/build/` or consumer Gradle intermediates |
| Debug APK | `expo-consumer/android/app/build/outputs/apk/debug/` |
| Release APK | `expo-consumer/android/app/build/outputs/apk/release/` |
| Release bundle | `expo-consumer/android/app/build/outputs/bundle/release/` |

Exact intermediate paths can change with Android Gradle Plugin versions; the final app dependency graph is the source of truth, not the presence of a manually copied AAR.
