# System architecture

## 1. Three different timelines

Understanding the SDK begins by separating configuration, build, and runtime.

```mermaid
flowchart TB
    subgraph Configuration[1. Configuration time]
        C1[app.json gateway list] --> C2[Payment config plugin registers with Core's]
        C2 --> C3[Generated Android and iOS configuration]
    end
    subgraph Build[2. Native build time]
        B1[Gradle builds the Kotlin project inside the Android app] --> B2[APK or AAB]
        B3[Core builds the Kotlin project into LokalSdkKmp.xcframework] --> B4[Xcode links app]
    end
    subgraph Runtime[3. Runtime]
        R1[JavaScript call] --> R2[Expo bridge]
        R2 --> R3[KMP SDK]
        R3 --> R4[Gateway SDK]
        R4 --> R5[Events back to JavaScript]
    end
    C3 --> B1
    C3 --> B3
    B2 --> R1
    B4 --> R1
```

The config plugins are not involved every time the app launches. They run during Expo prebuild. Gradle/Xcode build the generated native projects afterward, and the installed app uses only compiled native code at runtime.

## 2. Component connection map

```mermaid
flowchart LR
    subgraph Consumer[Consumer application]
        Config[app.json]
        UI[React Native UI]
    end
    subgraph CorePkg[@lokal-dev/react-native-core]
        CorePlugin[Core config plugin: withLokalSdk]
        Host[Kotlin project template → .lokal-kmp/host]
        Logger[LokalCore.setLogger]
    end
    subgraph Package[lokal-payment-expo-sdk]
        Plugin[Payment config plugin]
        Snippet[kmp/lokal-sdk.gradle.kts + optional bridges]
        JS[index.js and index.d.ts]
        AndroidBridge[Android Expo module]
        IOSBridge[iOS Expo module]
    end
    subgraph KMP[Lokal Payment KMP SDK]
        GradlePlugin[Payment Gradle plugin]
        Core[LokalPaymentSdk]
        Registry[Gateway registry]
        Adapters[Selected gateway modules]
    end
    subgraph Vendors[Native dependencies]
        AndroidVendor[Android vendor artifacts]
        AppleVendor[Apple Swift packages and frameworks]
    end

    Config --> Plugin
    Plugin -->|registers plugin id and properties| CorePlugin
    CorePlugin -->|copies, pastes the snippet, writes properties| Host
    Host --> Snippet
    Snippet --> GradlePlugin
    UI --> JS
    JS --> AndroidBridge
    JS --> IOSBridge
    AndroidBridge --> Host
    IOSBridge --> Host
    GradlePlugin --> Core
    GradlePlugin --> Adapters
    Core --> Registry
    Registry --> Adapters
    Adapters --> AndroidVendor
    Adapters --> AppleVendor
    Core -->|Log| Logger
```

## 3. Source ownership

| Concern | Owner | Important location |
|---|---|---|
| Public JS API and TypeScript types | Payment package | `lokal-payment-expo-sdk/index.js`, `index.d.ts` |
| Expo plugin entry | Payment package | `lokal-payment-expo-sdk/app.plugin.js` |
| Prebuild mutations | Payment package | `lokal-payment-expo-sdk/plugin/src/` (entry `withLokalPayment.ts`, with `options.ts` and `ios/`; the Android Gradle edits are Core's) |
| Payment's settings for the Kotlin project | Payment package | `lokal-payment-expo-sdk/kmp/lokal-sdk.gradle.kts`, `kmp/optional-bridges/` |
| Android JS/native bridge | Payment package | `lokal-payment-expo-sdk/android/src/main/...` |
| iOS JS/native bridge | Payment package | `lokal-payment-expo-sdk/ios/` |
| The app's Kotlin project, its framework, the logger | Core package | `@lokal-dev/react-native-core` (`kmp-host/` template, `withLokalSdk`, `LokalCore`) |
| Gateway dependency mapping | KMP SDK Gradle plugin | published `com.lokalapps.sdk.payment.settings` plugin |
| Payment orchestration and events | KMP SDK | published shared SDK artifacts |
| Gateway selection | Consumer | Expo plugin options in `app.json` |
| Payment/order data | Consumer | runtime JavaScript calls |

The Kotlin project belongs to the app, not to any SDK's package: one project per app, so that on iOS every Lokal SDK shares one framework and one copy of Core. Payment contributes to it through its Gradle plugin and its snippet, the way every Lokal SDK does.

## 4. Packaging differs by platform

```mermaid
flowchart TB
    Selection[One gateway selection]
    Selection --> AndroidPath
    Selection --> IOSPath

    subgraph AndroidPath[Android]
        A1[App's Gradle build includes :lokal-kmp] --> A2[Core's host plugin finds Payment's adapter inside it]
        A2 --> A3[Resolve selected Android variants]
        A3 --> A4[Compile bridge and project into app]
    end
    subgraph IOSPath[iOS]
        I1[Core builds :lokal-kmp on its own] --> I2[LokalSdkKmp.xcframework]
        I1 --> I3[Generated Swift package with Payment's vendor products]
        I2 --> I4[Xcode links Expo bridge and package]
        I3 --> I4
    end
```

Android does not need a manually copied AAR. It consumes the Kotlin project directly, which preserves Gradle variant metadata and transitive dependencies. iOS needs an Apple binary, so Core builds the project into an XCFramework, and Payment's gateway contributors describe the additional Swift dependencies and resources the generated package links.

## 5. Runtime dependency direction

Calls and logs move in different directions:

```mermaid
flowchart LR
    JS[JavaScript] -->|pay, status, configure| Native[Payment Expo bridge]
    Native -->|typed native values| SDK[KMP SDK]
    SDK -->|paymentEvents Flow| Native
    Native -->|Expo event| JS
    JS -->|LokalCore.setLogger| CoreNative[Core Expo module]
    CoreNative -->|LokalLogger implementation| Log[Core's Log]
    SDK -->|Log.d, Log.unexpected| Log
    Log -->|log event| JS
```

Payment never sees the logger. It writes to Core's `Log`, which forwards to whatever the app set through `LokalCore.setLogger`, for every Lokal SDK at once.

## 6. Architectural invariants

1. Consumers select logical gateways, not Maven artifact IDs or Swift package URLs.
2. The published KMP plugin remains the authority for gateway artifacts and native contributions.
3. One Kotlin project per app, owned by Core. Payment adds to it and never builds a project or framework of its own; `@lokal-dev/react-native-core` comes first in `app.json`'s plugins.
4. No payment-domain model is reimplemented in the Kotlin project; the optional bridges are one-function adapters.
5. Android and iOS bridges are thin platform adapters around the published KMP API.
6. Public JavaScript values are structured objects; any JSON serialization is internal to a native boundary.
7. Payment completion is observed through the event stream, not the `pay()` Promise. The Promise returns an operation ID after the operation is accepted.
8. Logging is Core's. Payment exposes no logger API.
9. Generated consumer state is reproducible and ignored by Git.
