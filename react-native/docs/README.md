# Architecture documentation

These documents describe the current implementation in `react-native/`. They distinguish four systems that are easy to confuse:

- **The KMP payment SDK** owns payment behavior, gateway contracts, gateway registration, and platform-specific vendor integration.
- **Core's React Native package** (`@lokal-dev/react-native-core`) owns the app's one Kotlin project, the framework it becomes on iOS, and the logger every Lokal SDK writes to.
- **The Payment React Native package** owns JavaScript types, native bridge modules, autolinking metadata, and the prebuild registration that adds Payment to the app's Kotlin project and Android build.
- **The consumer app** chooses gateways and supplies runtime data. It hosts the generated Android/iOS application but does not know individual native artifact names.

```mermaid
flowchart LR
    App[Consumer React Native app] --> JS[JS API]
    JS --> Bridge[Expo native bridge]
    Bridge --> KMP[KMP Lokal Payment SDK]
    KMP --> Gateway[Selected gateway adapter]
    Gateway --> Vendor[Vendor SDK or platform API]
    Vendor --> Gateway --> KMP --> Bridge --> JS --> App
```

## Reading order

1. [System architecture](./01-system-architecture.md)
2. [Configuration and Expo prebuild](./02-configuration-and-prebuild.md)
3. [Android build and runtime](./03-android-build-and-runtime.md)
4. [iOS build and runtime](./04-ios-build-and-runtime.md)
5. [Bridge API, data, events, and logging](./05-bridge-api-data-events-logging.md)
6. [Gateways and dependency selection](./06-gateways-and-dependency-selection.md)
7. [Build phases and troubleshooting](./07-build-phases-and-troubleshooting.md)

To integrate the SDK into an app, coding agents should follow the [integration guide for agents](./agent-integration-guide.md). The host mechanics these documents refer to are in [Core's README](https://github.com/lokal-app/lokal-core-mobile/blob/main/react-native/lokal-core-expo-sdk/README.md), also installed at `node_modules/@lokal-dev/react-native-core/README.md`.

## Vocabulary

| Term | Meaning here |
|---|---|
| Payment package | `lokal-payment-expo-sdk`, including JavaScript, Android, iOS, its config plugin and its Kotlin snippet |
| Core package | `@lokal-dev/react-native-core`: the Kotlin project template, Core's config plugin, and the logger module |
| Config plugin | Code executed by Expo prebuild to modify generated native projects |
| Kotlin project | The app's copy of Core's project at `.lokal-kmp/host`, where every Lokal SDK's modules are compiled; `:lokal-kmp` on Android |
| Kotlin snippet | Payment's `kmp/lokal-sdk.gradle.kts`, pasted into the Kotlin project's build script by Core |
| `LokalSdkKmp` | The one static XCFramework Core builds from the Kotlin project, which Swift imports |
| Expo bridge | Kotlin/Swift modules that expose KMP behavior to JavaScript |
| Gateway contributor | Payment Gradle plugin logic that contributes native dependencies, resources, plugins, or build steps |
| Optional bridge | A Kotlin function under `kmp/optional-bridges/` with an `available` and an `unavailable` variant, for an API that exists only when its gateway is selected |
| Generated state | `.lokal-kmp/` inside the consumer app; safe to regenerate and not committed |

## The shortest accurate explanation

At prebuild time, Core's plugin copies its Kotlin project into the app, pastes Payment's snippet into it with the package's folder, and writes the properties Payment's plugin registered: the gateway selection and Juspay's client ID. Inside that project, Payment's snippet turns the selection into Payment's Gradle DSL and adds the matching optional bridges. Android includes the project in the app's Gradle build; iOS builds the same project on its own into one framework with every Lokal SDK in it. At runtime, JavaScript calls an Expo native module, the native module calls the KMP SDK, KMP emits typed payment events back through the native module, and every log line goes through the logger the app set with Core.
