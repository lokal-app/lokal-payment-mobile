# iOS build and runtime

## 1. Why iOS uses CocoaPods and SwiftPM

The two package systems have different jobs:

| Mechanism | Responsibility |
|---|---|
| Expo autolinking + CocoaPods | Compiles and links the Swift Expo bridges: Core's (`LokalReactNativeCore`) and Payment's (`LokalReactNativePayment`) |
| Generated Swift package | Links the `LokalSdkKmp` XCFramework, selected vendor Swift packages, generated source targets, and Apple frameworks |

```mermaid
flowchart LR
    Xcode[Consumer Xcode app]
    Pod[CocoaPod: LokalReactNativePayment]
    CorePod[CocoaPod: LokalReactNativeCore]
    Swift[Swift Expo bridge sources]
    SPM[Generated Swift package: LokalSdkUmbrella]
    XCF[LokalSdkKmp.xcframework]
    Vendors[Selected vendor products]

    Xcode --> Pod --> Swift
    Pod --> CorePod
    Xcode --> SPM
    SPM --> XCF
    SPM --> Vendors
    Swift -. imports .-> XCF
```

Payment's podspec depends on `LokalReactNativeCore` and supplies framework search paths into `.lokal-kmp/build/XCFrameworks/current/LokalSdkKmp.xcframework` so Swift can compile `import LokalSdkKmp`. It deliberately does not vendor the XCFramework, because the generated Swift package already links that static binary; vendoring it twice would create duplicate-link failures.

## 2. The Kotlin project on iOS

Core builds the app's Kotlin project (`.lokal-kmp/host`) on its own, with `lokalBuildMode=ios`, into one static `LokalSdkKmp` framework per slice and combines them into `LokalSdkKmp.xcframework`. Core's README has the details: Kotlin 2.4.10, SKIE so Kotlin `Flow` appears as a Swift `AsyncSequence`, `iosArm64` and `iosSimulatorArm64` only, output under `.lokal-kmp/build`.

Payment's part of that build is what its Gradle plugin contributes once the snippet has set the gateways:

- `:shared`, the selected gateway modules and Core's runtime as exported API, so Swift sees `LokalPaymentSdk`, `JuspaySdk` and Core's `Log` by name;
- the selected optional bridges (`bridgeConfigureJuspay`), compiled into the same framework;
- each selected gateway's Apple contributions: a vendor Swift package (Razorpay, HyperSDK), a generated source target (`NativeIapBridge` with StoreKit), resources, and prebuild scripts (Juspay's `MerchantConfig.json` and `Info.plist` URL schemes).

There is intentionally no Intel simulator target. Physical devices use `ios-arm64`; Apple Silicon simulators use `ios-arm64-simulator`.

## 3. Prebuild sequence

```mermaid
sequenceDiagram
    participant Expo as Expo prebuild
    participant Payment as Payment config plugin
    participant Core as Core config plugin
    participant State as .lokal-kmp
    participant Gradle as Kotlin project (lokalBuildMode=ios)
    participant KMP as Payment Gradle plugin
    participant Xcode as Generated Xcode project

    Expo->>Payment: Execute mods
    Payment->>Core: withLokalSdk (plugin id, lokalGateways, juspayClientId)
    Payment->>Xcode: Optional StoreKit fixture
    Core->>State: Copy host, paste kmp/lokal-sdk.gradle.kts, write gradle.properties
    Core->>Gradle: Build the Debug framework
    Gradle->>KMP: Apply gateway selection
    KMP->>KMP: Add selected Apple contributions
    Gradle->>State: Build and stage LokalSdkKmp.xcframework
    Gradle->>State: Core's host plugin generates Package.swift and prebuild scripts
    Gradle->>Xcode: Core's host plugin attaches the local package and one scheme pre-action
```

Core's host wrapper reads the app's settings from `.lokal-kmp/gradle.properties`, exports each property as a Gradle project property and keeps the Gradle project cache under `.lokal-kmp`, leaving the installed npm packages read-only.

## 4. Generated Swift package

The package generated for an all-gateway configuration has this shape:

```text
LokalSdkUmbrella
├── binary target: LokalSdkKmp.xcframework (../../XCFrameworks/current)
├── RazorpayCheckout product from razorpay-pod (when selected)
├── HyperSDK product from hypersdk-ios (when Juspay is selected)
└── NativeIapBridge source target + StoreKit (when selected)
```

Only selected gateways should contribute dependencies. For example, a Razorpay-only build must not link HyperSDK, and a no-gateway build still links shared KMP core without gateway vendors. The product name is Core's: `LokalSdkUmbrella`, the same package another Lokal SDK's contributions would land in.

## 5. Xcode scheme pre-action

Some Apple dependencies require work immediately before each native build. Core's host plugin generates one aggregator script and one shared-scheme pre-action, titled "Lokal SDK build tools prebuild":

```mermaid
flowchart TD
    Xcode[Xcode build starts] --> Pre[Scheme pre-action]
    Pre --> Aggregate[lokal-prebuild.sh]
    Aggregate --> Kotlin[prebuild.d/00-kotlin-xcframework.sh]
    Kotlin --> Mode{Configuration}
    Mode -->|Debug| Debug[Build and stage Debug XCFramework]
    Mode -->|Release| Release[Build and stage Release XCFramework]
    Aggregate --> Gateway[Gateway scripts, e.g. prebuild.d/juspay.sh]
    Debug --> Compile[Xcode compile and link]
    Release --> Compile
    Gateway --> Compile
```

Core attaches the pre-action to the app scheme by editing the scheme text in place, which is why Payment's StoreKit selection in the same scheme survives. Gradle runs launched by that pre-action find it already registered and leave the scheme unchanged.

## 6. XCFramework slices and staging

The important generated path is:

```text
expo-consumer/.lokal-kmp/build/XCFrameworks/current/
└── LokalSdkKmp.xcframework/
    ├── ios-arm64/
    └── ios-arm64-simulator/
```

The `current` location is stable for Xcode and the podspec. The pre-action replaces its contents with the slice set for the active Debug or Release build before compilation.

## 7. Runtime call flow

```mermaid
sequenceDiagram
    actor User
    participant JS as React Native JavaScript
    participant Swift as LokalPaymentModule.swift
    participant SDK as LokalPaymentSdk.shared
    participant Gateway as iOS gateway implementation

    User->>JS: Tap Pay
    JS->>JS: JSON.stringify(backend order object)
    JS->>Swift: pay(order JSON text)
    Swift->>SDK: pay(orderJson:)
    SDK->>SDK: validate envelope
    SDK->>Gateway: Start payment
    SDK-->>Swift: operationId
    Swift-->>JS: Resolve Promise(operationId)
```

The order crosses into Kotlin as JSON text, through `LokalPaymentSdk.pay(orderJson:)`: direct casting of arbitrary Swift dictionaries to Kotlin `JsonElement` is not type-safe, so the SDK offers the text form for exactly this caller. It does not make the public JS API string-based. The same rule is why `juspayConfigure` hands the Kotlin bridge a JSON string.

## 8. Event collection through SKIE

SKIE turns `LokalPaymentSdk.shared.paymentEvents` into an async sequence, so committed/generated Kotlin Flow helper code is unnecessary.

```mermaid
sequenceDiagram
    participant JS
    participant Swift as Swift Expo module
    participant Task as Swift Task
    participant Flow as SKIE AsyncSequence

    JS->>Swift: addListener(onPaymentEvent)
    Swift->>Task: create Task
    Task->>Flow: for await event
    Flow-->>Task: LokalPaymentEvent
    Task->>Swift: Convert KMP types to Expo Records
    Swift-->>JS: sendEvent(onPaymentEvent)
    JS->>Swift: Remove listener
    Swift->>Task: cancel
```

The Swift module uses typed record adapters for events, gateway status, and UPI apps. Dynamic KMP `JsonObject` fields are read with Core's `BridgeJson.property(_:of:)` from `LokalReactNativeCore`, which turns them into text inside Kotlin and back into a JS value. Backend JSON going in (the order, the Juspay init payload) arrives from the package's JS wrapper already as JSON text and is passed to Kotlin unchanged. An event whose fields can't be converted reaches JS as `bridge_contract_error` with its operation ID, never silently dropped.

## 9. Gateway registration

Selected iOS gateway artifacts register themselves with the shared registry through Kotlin/Native eager initialization. The Expo bridge does not register gateways manually. A platform-unsupported gateway may still be part of the logical SDK enum but reports unavailable on iOS.

## 10. iOS output and source locations

| Item | Location |
|---|---|
| Swift Expo bridge | `lokal-payment-expo-sdk/ios/` |
| Podspec/autolinking definition | `lokal-payment-expo-sdk/ios/LokalReactNativePayment.podspec` |
| The app's Kotlin project and its iOS settings | `expo-consumer/.lokal-kmp/host/`, `expo-consumer/.lokal-kmp/gradle.properties` |
| XCFramework | `.lokal-kmp/build/XCFrameworks/current/` |
| Generated Swift package and prebuild scripts | `.lokal-kmp/build/lokal/LokalSdkUmbrella/` |
| Xcode application product | Xcode DerivedData or an explicitly supplied build directory |

Do not edit generated SwiftPM or prebuild files to make a permanent fix. Their source of truth is Payment's Gradle plugin, Core's host plugin, or the Expo config plugins.
