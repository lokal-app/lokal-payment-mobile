# Adding a payment gateway

This guide is for a contributor who adds a payment gateway to the Lokal Payment SDK. It goes from a clean checkout to a gateway module that builds, registers itself, passes the API check and has tests. To use the SDK in an app, read [integrating-the-sdk.md](integrating-the-sdk.md) instead.

Paths are relative to `kmp/sdk/`, the SDK's Gradle build, unless they start with `kmp/` or `react-native/`.

The code in this guide is taken from the gateways in `gateways/`, trimmed. Read these three end to end before you start:

| Gateway | Read it for |
|---|---|
| `gateways/upi-intent` | The smallest gateway: both platforms, no vendor SDK |
| `gateways/razorpay-checkout` | A vendor SDK on Android and on iOS |
| `gateways/native-iap` | A gateway on one platform only, with a Swift bridge |

## How a gateway plugs in

```text
kmp/sdk/
├── shared/           # The gateway-independent core: LokalPaymentSdk, the handler contract, results and events
├── webview/          # A WebView with a JavaScript bridge, for a gateway that shows a web page
├── test-kit/         # Helpers for every module's tests; never published
├── gateways/         # One module per gateway, each published as its own artifact
├── gradle-plugins/   # What an app's build uses: the gateway list, and what each gateway needs from that build
└── buildSrc/         # Build helpers for gateway modules
```

A gateway is a module of its own. `shared` knows no gateway, a gateway depends on `shared`, and gateways never depend on each other. An app lists the gateways it ships, and Payment's Gradle plugin adds one artifact per gateway at the plugin's own version:

```kotlin
lokalSdkHost {
    payment {
        gateways = listOf(RAZORPAY_CHECKOUT, UPI_INTENT)
    }
}
```

Payment is built on Lokal Core (`com.lokalapps.sdk.core`). Core's producer plugin, applied once in the root `build.gradle.kts`, gives every Kotlin Multiplatform module Core's runtime as an API dependency, so a gateway uses Core's `Log` and `HostApp` without declaring anything.

### One payment

```text
The app's backend creates an order and returns it as JSON
   ↓  the app passes it on; the SDK never makes this call
LokalPaymentSdk.pay(order)                 returns an operation id
   ↓  checks the order and finds the handler registered for its gateway
handler.pay(gateway_checkout_config)       your module
   ↓  decodes the config, runs the vendor SDK, maps its callback
one PaymentResult                          Success, Pending, Cancelled or Failure
   ↓  wrapped with the operation id, the order id, the gateway and the order's metadata
LokalPaymentSdk.paymentEvents              the app collects LokalPaymentEvent
```

The order is a JSON object with `payment_order_id`, `gateway_checkout` (a `PaymentGateway` code), `gateway_checkout_config` (an object only the gateway reads) and an optional `metadata`.

### Registration

An app writes no code to register a gateway. Each handler is an `object` whose `init` block calls `LokalPaymentSdk.register(this)`, and the module makes that run when the app starts: an AndroidX App Startup initializer on Android, an `@EagerInitialization` property on iOS. Registration lasts for the life of the process, and there is no unregister.

`LokalPaymentSdk` answers for a gateway that can't pay, so a handler never has to:

| Case | What the app gets |
|---|---|
| The order names a code `PaymentGateway` doesn't have | `pay` throws `InvalidPaymentOrderJsonException` |
| The gateway's module isn't in the app | A `Failure` with code `unsupported_gateway` |
| The module registered the gateway as unavailable on this platform | A `Failure` with the module's reason code |
| The handler's `readiness()` is `NotReady` | A `Failure` with that reason code |

## The API a gateway uses

What a gateway module needs from `shared` to register itself and report a result is marked `@PaymentModuleApi` (`shared/src/commonMain/kotlin/com/lokalapps/sdk/payment/PaymentModuleApi.kt`). The marker is an opt-in requirement at error level:

- An app that touches marked API doesn't compile. Marked API is hidden from Swift as well.
- A module in the SDK's build uses it freely. The root `build.gradle.kts` gives the opt-in to every Kotlin Multiplatform module, so a new gateway needs no `@OptIn`:

  ```kotlin
  if (name != "test-kit") compilerOptions.optIn.add("com.lokalapps.sdk.payment.PaymentModuleApi")
  ```

  `test-kit` is left out because it doesn't depend on `shared`, so the compiler wouldn't find the marker there.
- Marked API isn't part of the public API, and may change in any release. That's safe because Payment's modules are always used together at one version, the one Payment's Gradle plugin puts on each of them.
- An `abiValidation` filter in `shared/build.gradle.kts` and `webview/build.gradle.kts` leaves marked API out of those modules' `*.klib.api` files. Their Android files (`api/android/*.api`) are written without the filter and still list it.

| Marked: for gateway modules only | Where |
|---|---|
| `PaymentGatewayHandler`, `TypedPaymentGatewayHandler`, `gatewayCallbackFlow`, `GatewayResultScope` | `shared`, `PaymentGatewayHandler.kt` |
| `LokalPaymentSdk.register`, `LokalPaymentSdk.registerUnavailable` | `shared`, `LokalPaymentSdk.kt` |
| `GatewayReadiness`, `GatewayCapability` | `shared`, `model/GatewayMetadata.kt` |
| `lenientJson` | `shared`, `json/LenientJson.kt` |
| `SinglePendingOperation`, `OperationProxy`, `BridgeErrorCodes` (Android) | `shared`, `infrastructure/` |
| The whole public surface of `webview` | `webview` |

A gateway also uses types an app can see: `PaymentGateway`, `GatewayMetadata`, `PaymentGatewayEvent` with its `PaymentResult`, `CancelReason`, and the JSON helpers `toJsonObject()`, `toOrgJson()` (Android) and `toPlainMap()` (iOS). Those are public API, and the rules in [API files](#12-commit-the-api-files) hold for them.

### The handler

```kotlin
@PaymentModuleApi
interface PaymentGatewayHandler {
    val gateway: PaymentGateway
    val metadata: GatewayMetadata
    fun readiness(): GatewayReadiness = GatewayReadiness.Ready
    val capabilities: Set<GatewayCapability> get() = emptySet()
    fun pay(gatewayConfig: JsonObject): Flow<PaymentGatewayEvent>
}

@PaymentModuleApi
interface TypedPaymentGatewayHandler<T> : PaymentGatewayHandler {
    val configSerializer: KSerializer<T>

    override fun pay(gatewayConfig: JsonObject): Flow<PaymentGatewayEvent> =
        gatewayCallbackFlow(gatewayConfig, configSerializer) { config -> handle(config) }

    suspend fun GatewayResultScope.handle(config: T)
}
```

Every gateway implements `TypedPaymentGatewayHandler` and writes `handle`, never `pay`. The inherited `pay` decodes `gateway_checkout_config` with `configSerializer` and calls `handle` with a `GatewayResultScope`. A config that can't be decoded becomes one `Failure` with code `bad_gateway_config`, and `handle` doesn't run.

| Member | What it is |
|---|---|
| `gateway` | The `PaymentGateway` entry this handler pays for |
| `metadata` | `GatewayMetadata(moduleVersion, vendorSdkVersion, extras)`: the module's version and the vendor SDK's, both written into the code by the build. An app reads it from `LokalPaymentSdk.gatewayStatus()` |
| `readiness()` | `Ready` by default. Override it only when the gateway needs a setup call from the app first (see [step 10](#10-setup-from-the-app-only-when-needed)) |
| `capabilities` | Empty by default. See [The gateway's screen](#the-gateways-screen) |
| `configSerializer` | The serializer of the gateway's config type |

### What `handle` may do

`GatewayResultScope` is all a handler has to report with:

| Function | What it does |
|---|---|
| `sendTerminal(result)` | Sends the payment's one result and closes the flow. A second call is reported through `Log.nonFatal` and dropped, so a vendor SDK that calls back twice needs no guard |
| `runUntilClosed(start, cleanup)` | Runs `start`, keeps the flow open until the result is sent, and always runs `cleanup`: after the result, when the collector is cancelled, and when `start` throws. A gateway that reports nothing for 30 minutes after `start` returns is settled as `Pending` with no gateway data |
| `sendUi(event)` | Sends `GatewayUi.Presented`, for a gateway that declares `SELF_REPORTS_UI` |
| `launch { }` | Starts a coroutine that is cancelled with the flow, for a result that arrives on another stream (`native-iap` waits on StoreKit's transaction updates this way) |
| `close(cause)` | Closes the flow. A flow that closes with no result is reported as a `Failure`, and no gateway calls it |

A handler that throws is caught by `LokalPaymentSdk`, which reports a `Failure` with code `payment_flow_failed`.

### Results

`handle` sends exactly one `PaymentResult` (`shared`, `model/PaymentResult.kt`):

| Result | When |
|---|---|
| `Success(gatewayData)` | The gateway reported a payment. `gatewayData` is what the app's backend verifies |
| `Pending(gatewayData)` | The outcome can't be known on the device: the payment went to another app, or the gateway's screen was destroyed before it reported. The app asks its backend |
| `Cancelled(reason)` | The user dismissed the payment: `CancelReason.USER_DISMISSED`, or `UNKNOWN` |
| `Failure(code, message, gatewayData)` | Everything else. `gatewayData` is the gateway's raw result when it gave one, otherwise `null` |

The SDK never verifies a payment. `LokalPaymentEvent.resultBody()` puts `gatewayData` under `gateway_checkout_data` in the body the app posts to its backend, so the keys of a gateway's result are a contract with that backend.

### The gateway's screen

`PaymentGatewayEvent.GatewayUi.Presented` tells the app the gateway has taken over the screen, and `Dismissed` that it has left. A handler normally sends neither: `LokalPaymentSdk` sends `Presented` 500 ms after the payment starts, unless the result came first, and `Dismissed` just before the result.

A gateway whose screen comes up later, after slow work of its own, declares `GatewayCapability.SELF_REPORTS_UI` and calls `sendUi(PaymentGatewayEvent.GatewayUi.Presented)` at the real moment. `LokalPaymentSdk` still sends `Dismissed`. `juspay` and `native-iap` do this.

## Before you start

To build every target you need a Mac with Xcode: the iOS targets are `iosArm64` and `iosSimulatorArm64`. A gateway with a vendor SDK on iOS also needs network access when it builds, to download the vendor's framework.

Pick the names first. `upi-intent` has them all in the plain form:

| Name | `upi-intent` has | Rule |
|---|---|---|
| Gateway code | `upi_intent` | The string the app's backend sends in `gateway_checkout` |
| `PaymentGateway` entry | `UPI_INTENT("upi_intent")` | Holds the code |
| Gradle project | `:gateways:upi-intent`, in `gateways/upi-intent/` | The project name is the Maven artifact: `com.lokalapps.sdk.payment:upi-intent` |
| `LokalGateway` entry | `UPI_INTENT("upi-intent")` | Holds the project name. Give the entry the `PaymentGateway` entry's name |
| Android namespace | `com.lokalapps.sdk.payment.upiintent` | Different from every other module's |
| Kotlin package | `com.lokalapps.sdk.payment.upiintent` | The namespace. Don't share a package with another gateway (rule 9) |

The steps below call your gateway `<gateway>`.

## Steps

### 1. Add the gateway's code

Add an entry to `PaymentGateway` (`shared/src/commonMain/kotlin/com/lokalapps/sdk/payment/model/PaymentGateway.kt`), with the code the app's backend sends:

```kotlin
enum class PaymentGateway(val code: String) {
    RAZORPAY_CHECKOUT("razorpay_checkout"),
    // ...
    WEB_CHECKOUT("web_checkout");
```

Add the code to the list `PaymentGatewayTest` holds (`shared/src/commonTest/.../model/PaymentGatewayTest.kt`, the test "codes are the documented backend values"). This entry and that line are the only changes a gateway makes to `shared`'s sources.

`PaymentGateway` is public, and an app receives it. Enums and sealed types an app receives may grow, so a new entry is not a break.

### 2. Create the module

Create `gateways/<gateway>/build.gradle.kts`. This is `gateways/upi-intent/build.gradle.kts` without its one Android dependency, and it is all a gateway with no vendor SDK needs:

```kotlin
import com.lokalapps.sdk.payment.buildsrc.registerModuleVersionTask
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.kotlin.serialization)
    `maven-publish`
}

group = "com.lokalapps.sdk.payment"

val generateModuleVersion = registerModuleVersionTask(
    taskName = "generateModuleVersion",
    packageName = "com.lokalapps.sdk.payment.upiintent",
)

val publishedKotlinBaseline = KotlinVersion.fromVersion(
    libs.versions.published.kotlin.baseline.get().substringBeforeLast('.'),
)

kotlin {
    compilerOptions {
        languageVersion.set(publishedKotlinBaseline)
        apiVersion.set(publishedKotlinBaseline)
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }

    android {
        namespace = "com.lokalapps.sdk.payment.upiintent"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()

        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_11)
        }

        withHostTest {}
    }

    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonTest.dependencies { implementation(project(":test-kit")) }
        commonMain {
            kotlin.srcDir(generateModuleVersion)
            dependencies {
                api(project(":shared"))
                implementation(kotlin("stdlib", libs.versions.published.kotlin.baseline.get()))
                implementation(libs.kotlinx.coroutines.core)
                implementation(libs.kotlinx.serialization.json)
            }
        }
    }
}
```

| Line | Why |
|---|---|
| `group` | Every module publishes under `com.lokalapps.sdk.payment` |
| `registerModuleVersionTask` | Writes `internal const val MODULE_VERSION` into `packageName`, from the build's version, for `GatewayMetadata`. From `buildSrc`. The package must be the module's own (rule 9) |
| `publishedKotlinBaseline` | Published modules compile at the oldest Kotlin language and API level they support, `published-kotlin-baseline` in `gradle/libs.versions.toml` |
| `withHostTest {}` | Lets the common tests run on the Android host |
| `iosArm64()`, `iosSimulatorArm64()` | The only iOS targets. No framework is built here: the module publishes Kotlin libraries, and the app's build assembles the framework |
| `api(project(":shared"))` | The gateway's public start-up class names a `shared` type |

Then:

- In `settings.gradle.kts`, add `include(":gateways:<gateway>")`.
- In `gradle-plugins/host-spi/src/main/kotlin/com/lokalapps/sdk/payment/host/LokalPaymentSdkExtension.kt`, add an entry to `LokalGateway`. It holds the Gradle project name, which is the artifact Payment's plugin adds for an app that selects the entry. Nothing checks that the two match: a wrong name shows up in an app as a dependency that can't be found. Without an entry no app can select the gateway.

  ```kotlin
  enum class LokalGateway(val artifactId: String) {
      RAZORPAY_CHECKOUT("razorpay-checkout"),
      RAZORPAY_CUSTOM_UI("razorpay-customui"),
      UPI_INTENT("upi-intent"),
      // ...
  }
  ```

Add no Compose or Compose Multiplatform dependency (rule 2). `upi-intent` draws its app chooser with Android Views and UIKit.

#### A vendor SDK on Android

From `gateways/razorpay-checkout`. Put the SDK's version and coordinates in `gradle/libs.versions.toml`:

```toml
[versions]
razorpay-checkout = "<version>"

[libraries]
razorpay-checkout = { module = "com.razorpay:checkout", version.ref = "razorpay-checkout" }
```

Depend on it as `implementation`, and write its version into the code for `GatewayMetadata`:

```kotlin
val generateAndroidVendorVersion = registerVendorVersionTask(
    taskName = "generateAndroidVendorVersion",
    packageName = "com.lokalapps.sdk.payment.checkout",
    vendorSdkVersion = libs.versions.razorpay.checkout.get(),
)
```

```kotlin
androidMain {
    kotlin.srcDir(generateAndroidVendorVersion)
    dependencies {
        implementation(libs.razorpay.checkout)
    }
}
```

`registerVendorVersionTask` writes `internal actual val VENDOR_SDK_VERSION`, so `commonMain` declares `internal expect val VENDOR_SDK_VERSION: String` and each platform registers its own task. With `asActual = false` it writes a plain `const val`, for a gateway on one platform. A gateway with no vendor SDK passes the text `"none"` to `GatewayMetadata` (`upi-intent`).

If the vendor SDK needs R8 keep rules, publish them with the module, as `razorpay-checkout` does:

```kotlin
optimization {
    consumerKeepRules.apply {
        publish = true
        file("consumer-rules.pro")
    }
}
```

#### A vendor SDK on iOS

iOS integration is Swift Package Manager only. The SDK's build downloads the vendor's framework to compile Kotlin bindings against it, and ships no vendor binary: the app links the vendor's Swift package, which the gateway's host contributor asks for ([step 9](#9-what-the-apps-build-needs-only-when-needed)). One entry in `gradle/libs.versions.toml` (`razorpay-spm-ios`) sets the version for both, so the bindings and the linked package can't differ.

The download task is Core's `FetchXcFramework`. From `gateways/razorpay-checkout/build.gradle.kts`:

```kotlin
val iosVendorSdkVersion = libs.versions.razorpay.spm.ios.get()

val fetchRazorpayXcFramework = tasks.register("fetchRazorpayXcFramework", FetchXcFramework::class.java) {
    vendorVersion.set(iosVendorSdkVersion)
    frameworkName.set("razorpay-pod-$iosVendorSdkVersion/Pod")
    downloadUrl.set("https://codeload.github.com/razorpay/razorpay-pod/zip/refs/tags/$iosVendorSdkVersion")
    outputDirectory.set(layout.buildDirectory.dir("vendorXcFrameworks/RazorpayPod"))
}
val razorpayPodDir = fetchRazorpayXcFramework.map {
    layout.buildDirectory.dir("vendorXcFrameworks/RazorpayPod").get()
}
tasks.matching { it.name.startsWith("cinteropRazorpay") }.configureEach {
    inputs.property("razorpayPodVersion", iosVendorSdkVersion)
    dependsOn(fetchRazorpayXcFramework)
}
```

Each iOS target gets a cinterop against the downloaded framework. The simulator target is the same with the `ios-arm64_x86_64-simulator` folder:

```kotlin
iosArm64 {
    compilations.getByName("main").cinterops.create("Razorpay") {
        defFile(project.file("src/nativeInterop/cinterop/Razorpay.def"))
        compilerOpts(
            "-fmodules",
            "-F${razorpayPodDir.get().asFile}/RazorpayStandard.xcframework/ios-arm64",
            "-F${razorpayPodDir.get().asFile}/core/RazorpayCore.xcframework/ios-arm64",
        )
    }
}
```

`src/nativeInterop/cinterop/Razorpay.def` names the vendor's module and the Kotlin package the bindings go to:

```text
language = Objective-C
modules = RazorpayStandard
package = vendor.razorpay
```

The cinterop tasks depend on the download by hand, and take the version as an input, because Gradle can't see either through `compilerOpts`. The download goes to the module's `build/` folder: commit no vendor code or binary.

A test executable can't link the vendor framework, so the module turns its iOS test binaries off, with the reason. Its common tests then run on the Android host only:

```kotlin
lokalSdk {
    skipIosTestBinaries(
        "iosMain binds to the vendored Razorpay.xcframework. The framework search " +
            "path is passed to cinterop only, so linking a test executable fails with " +
            "\"Could not find or use auto-linked framework 'Razorpay'\".",
    )
}
```

Payment runs on iOS 15.1 and later, which is Core's minimum, and no gateway may need more.

### 3. The config type

In `commonMain`, an `internal` serializable class for what `gateway_checkout_config` holds. From `gateways/razorpay-checkout`:

```kotlin
@Serializable
internal data class RazorpayCheckoutConfig(
    @SerialName("razorpay_key") val razorpayKey: String,
    @SerialName("data") val data: JsonObject,
)
```

Declare only the fields the module reads itself. What the vendor SDK takes whole stays a `JsonObject` and is passed on as it came (rule 5). Write no decoder: `shared` decodes with the handler's `configSerializer`, through `lenientJson`, which ignores keys the class doesn't declare.

### 4. The result mapping

In `commonMain`, plain functions from the vendor's callback values to a `PaymentResult`, so they can be tested without the vendor SDK. From `gateways/razorpay-checkout`, `RazorpayResultMapper.kt`:

```kotlin
internal object RazorpayErrorCodes {
    const val PAYMENT_CANCELLED = 0
}

@Serializable
internal data class RazorpayCheckoutResult(
    @SerialName("razorpay_payment_id") val paymentId: String,
    @SerialName("razorpay_order_id") val orderId: String?,
    @SerialName("razorpay_signature") val signature: String,
)

internal fun razorpaySuccess(paymentId: String, orderId: String?, signature: String): PaymentResult =
    PaymentResult.Success(
        RazorpayCheckoutResult(
            paymentId = paymentId,
            orderId = orderId,
            signature = signature
        ).toJsonObject(),
    )

internal fun razorpayErrorToResult(code: Int, description: String?): PaymentResult =
    if (code == RazorpayErrorCodes.PAYMENT_CANCELLED) {
        PaymentResult.Cancelled(CancelReason.USER_DISMISSED)
    } else {
        PaymentResult.Failure(code = code.toString(), message = description ?: "")
    }
```

- The result type's keys are what the app's backend verifies. `toJsonObject()` (`shared`, `json/LenientJson.kt`) encodes a serializable object, and keeps a `null` field as a key with a null value.
- Decide here whether a vendor code is a cancel or a failure, with the gateway's own code (rule 6). An app shows different screens for the two, and codes differ between gateways: Razorpay Checkout cancels with `0`, Razorpay Custom UI with `5`.

### 5. The handler

In `commonMain`, or in the one platform's source set for a gateway on one platform. It is `internal`: an app never names it. `gateways/razorpay-checkout`, `RazorpayCheckoutGatewayHandler.kt`:

```kotlin
internal object RazorpayCheckoutGatewayHandler : TypedPaymentGatewayHandler<RazorpayCheckoutConfig> {

    private const val TAG = "RazorpayCheckout"

    override val gateway: PaymentGateway = PaymentGateway.RAZORPAY_CHECKOUT

    override val metadata: GatewayMetadata = GatewayMetadata(
        moduleVersion = MODULE_VERSION,
        vendorSdkVersion = VENDOR_SDK_VERSION,
    )

    override val configSerializer = RazorpayCheckoutConfig.serializer()

    init {
        LokalPaymentSdk.register(this)
    }

    override suspend fun GatewayResultScope.handle(config: RazorpayCheckoutConfig) {
        val client = createRazorpayCheckoutClient()
        val listener = object : RazorpayPaymentResultListener {
            override fun onPaymentSuccess(paymentId: String, orderId: String?, signature: String) {
                Log.d { "[$TAG] payment success, paymentId=$paymentId, orderId=$orderId" }
                sendTerminal(razorpaySuccess(paymentId, orderId, signature))
            }

            override fun onPaymentError(code: Int, description: String?) {
                Log.w { "[$TAG] payment error, code=$code, description=$description" }
                sendTerminal(razorpayErrorToResult(code, description))
            }

            override fun onCheckoutUiDestroyed() {
                Log.w { "[$TAG] checkout UI destroyed before any result, settling as pending" }
                sendTerminal(razorpayUiDestroyed())
            }
        }
        runUntilClosed(
            start = {
                client.setPaymentResultListener(listener)
                Log.d { "[$TAG] opening checkout" }
                client.openCheckout(config)
            },
            cleanup = { client.setPaymentResultListener(null) },
        )
    }
}
```

- `RazorpayCheckoutClient` and `RazorpayPaymentResultListener` are the gateway's own small interfaces in `commonMain`. `createRazorpayCheckoutClient()` is an `internal expect fun` with one `actual` per platform ([step 7](#7-the-platform-clients)).
- The `init` block registers and does nothing else (rule 11).
- Keep the handler `internal`. Its config type is in its member signatures, and Kotlin doesn't let a public declaration show an internal type, so a public handler would make the config type public API.
- A check that must fail the payment goes at the top of `handle`: send a `Failure` with `sendTerminal` and return. It runs after the config is decoded, so a bad config is reported first. `web-checkout` refuses a URL that isn't HTTPS this way.

### 6. The start-up hooks

A Kotlin `object` is created on first use, so each platform needs something that touches the handler when the app starts.

Android: a class that extends Core's `SdkInitializer`, in `androidMain`. `gateways/razorpay-checkout`, `RazorpayCheckoutInitializer.kt`:

```kotlin
class RazorpayCheckoutInitializer : SdkInitializer<PaymentGatewayHandler>() {

    override fun start(context: Context): PaymentGatewayHandler = RazorpayCheckoutGatewayHandler

    /** Declared on the hook itself, not inherited: AndroidX Startup's lint reads it from this class. */
    override fun dependencies(): List<Class<out Initializer<*>>> = emptyList()
}
```

Declare it in the module's `src/androidMain/AndroidManifest.xml`, under App Startup's provider. The entry is named by the class, and the manifest merges into the app's:

```xml
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:tools="http://schemas.android.com/tools">
    <application>
        <provider
            android:name="androidx.startup.InitializationProvider"
            android:authorities="${applicationId}.androidx-startup"
            android:exported="false"
            tools:node="merge">
            <meta-data
                android:name="com.lokalapps.sdk.payment.razorpay.RazorpayCheckoutInitializer"
                android:value="androidx.startup" />
        </provider>
    </application>
</manifest>
```

`start` runs on the main thread before the app's `Application.onCreate`, and Core's `HostApp` is ready when it does. The class is public, so it is in the module's API files. The module declares no App Startup dependency: it comes with Core's runtime.

iOS: a top-level property in `iosMain`. `gateways/razorpay-checkout`, `RazorpayCheckoutEagerInit.kt`:

```kotlin
@file:OptIn(ExperimentalStdlibApi::class)

package com.lokalapps.sdk.payment.razorpay

import kotlin.native.EagerInitialization

@Suppress("DEPRECATION", "unused")
@EagerInitialization
private val eagerRegistration = RazorpayCheckoutGatewayHandler
```

The property looks unused and must stay: `@EagerInitialization` makes it initialize before `main()`, which runs the handler's `init` block. Two things follow:

- It runs before UIKit is up. Keep the property and the `init` block to the registration alone (rule 11).
- The annotation is experimental. If a Kotlin release stops honouring it, the gateway stops registering on iOS and nothing fails to compile. After a Kotlin upgrade, check on iOS that the gateway is still in `LokalPaymentSdk.gatewayStatus().available`.

### 7. The platform clients

A gateway takes no Activity or view controller from the app. It reads the current one from Core's `HostApp` when a payment starts: `HostApp.currentActivity` on Android, `HostApp.topViewController()` on iOS. Either may be `null`, and that is a `Failure`.

#### Android

A vendor SDK that reports to the Activity that opened it, or through `onActivityResult`, gets an Activity the module owns, so the app implements nothing (rule 8). `shared` has the two classes that carry a payment through such an Activity:

- `SinglePendingOperation<D, L>` holds the one payment in flight: the data the Activity needs to start it, and the listener waiting for its result. `tryInstall` returns `null` while a payment is unsettled.
- `OperationProxy` belongs to the Activity. `takeLaunchOrSettle()` gives it the data to start with. `deliverTerminal { }` reports the vendor's result once and finishes the Activity. If the Activity is destroyed while the payment is unsettled, the proxy calls the lambda it was built with, which tells the listener no result is coming.

The client, from `gateways/razorpay-checkout`, `AndroidRazorpayCheckoutClient.kt`:

```kotlin
override fun openCheckout(config: RazorpayCheckoutConfig) {
    val activity = HostApp.currentActivity
    if (activity == null) {
        listener?.onPaymentError(ACTIVITY_UNAVAILABLE_ERROR, "razorpay_activity_unavailable")
        return
    }
    val launch = CheckoutLaunch(key = config.razorpayKey, data = config.data.toOrgJson())
    val entry = razorpayCheckoutOperation.tryInstall(launch, listener)
    if (entry == null) {
        listener?.onPaymentError(BRIDGE_BUSY_ERROR, BridgeErrorCodes.HANDOFF_IN_PROGRESS)
        return
    }
    try {
        activity.startActivity(Intent(activity, RazorpayCheckoutActivity::class.java))
    } catch (t: Throwable) {
        razorpayCheckoutOperation.clearIfOwned(entry)
        listener?.onPaymentError(ACTIVITY_LAUNCH_ERROR, BridgeErrorCodes.ACTIVITY_LAUNCH_FAILED)
    }
}
```

The Activity, from `RazorpayCheckoutActivity.kt`:

```kotlin
internal val razorpayCheckoutOperation = SinglePendingOperation<CheckoutLaunch, RazorpayPaymentResultListener>()

internal class CheckoutLaunch(
    val key: String,
    val data: JSONObject,
)

internal class RazorpayCheckoutActivity : ComponentActivity(), PaymentResultWithDataListener {

    private val proxy = OperationProxy(this, razorpayCheckoutOperation, TAG) { listener ->
        listener.onCheckoutUiDestroyed()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val launch = proxy.takeLaunchOrSettle() ?: return

        try {
            Checkout().apply { setKeyID(launch.key) }.open(this, launch.data)
        } catch (t: Throwable) {
            deliverError(GENERIC_ERROR, t.message)
        }
    }

    override fun onPaymentSuccess(razorpayPaymentId: String?, paymentData: PaymentData?) {
        proxy.deliverTerminal { listener ->
            listener.onPaymentSuccess(
                paymentId = razorpayPaymentId.orEmpty(),
                orderId = paymentData?.orderId,
                signature = paymentData?.signature.orEmpty(),
            )
        }
    }

    override fun onPaymentError(code: Int, description: String?, paymentData: PaymentData?) {
        deliverError(code, description)
    }

    private fun deliverError(code: Int, description: String?) {
        proxy.deliverTerminal { listener -> listener.onPaymentError(code, description) }
    }
}
```

- The Activity extends `ComponentActivity`, because `OperationProxy` watches its lifecycle. `shared` passes `androidx.activity` on as an API dependency.
- Call `takeLaunchOrSettle()` first in `onCreate`. On `null`, return and start nothing: the Activity was recreated after the payment had started, and starting it again could charge twice.
- The gateways in this repo report a destroyed screen as `Pending`, because the payment may have gone through.
- `toOrgJson()` (`shared`) turns a `JsonObject` into the `org.json.JSONObject` Android vendor SDKs take.

Declare the Activity in the module's manifest, not exported and translucent, beside the start-up entry:

```xml
<activity
    android:name="com.lokalapps.sdk.payment.razorpay.RazorpayCheckoutActivity"
    android:exported="false"
    android:configChanges="orientation|keyboardHidden|screenSize|screenLayout|smallestScreenSize|uiMode|locale|layoutDirection|density|fontScale"
    android:theme="@android:style/Theme.Translucent.NoTitleBar" />
```

`configChanges` is wide on purpose: each recreation it avoids is a payment that would end as `Pending`.

#### iOS

The client calls the bindings from the cinterop and presents on `HostApp.topViewController()`. From `gateways/razorpay-checkout`, `IOSRazorpayCheckoutClient.kt`:

```kotlin
override fun openCheckout(config: RazorpayCheckoutConfig) {
    val viewController = HostApp.topViewController()
    if (viewController == null) {
        listener?.onPaymentError(VIEW_CONTROLLER_UNAVAILABLE_ERROR, "razorpay_no_view_controller")
        return
    }
    val instance = RazorpayCheckout.initWithKey(config.razorpayKey, andDelegateWithData = paymentCompletionDelegate)
    razorpay = instance
    instance.open(
        config.data.toPlainMap(),
        displayController = viewController,
    )
}
```

The vendor's delegate is an `NSObject` the client owns, which forwards to the gateway's listener. `toPlainMap()` (`shared`) turns a `JsonObject` into the dictionary iOS vendor SDKs take, with booleans as real booleans.

### 8. Logging

Log through Core's `Log` (`com.lokalapps.sdk.core.logging.Log`), never `println`, `android.util.Log` or `NSLog`. Core's compiler plugin puts the SDK's name on every line, so don't write it in a message. A tag for the gateway helps:

```kotlin
Log.d { "[$TAG] opening checkout" }
Log.w { "[$TAG] payment error, code=$code, description=$description" }
```

- Log before the call that opens the vendor's screen, and in each callback.
- Don't log the config or anything about the customer. Log ids, codes and what happened.
- Don't repeat what `LokalPaymentSdk` logs for every gateway: the screen events and the result.
- No `Log` call in the handler's `init` block or in a start-up hook (rule 11).

### 9. What the app's build needs (only when needed)

A gateway may need something from the app's own build. It never asks the app's developer to add it by hand: it ships a contributor, a small JVM module beside the gateway, and Payment's Gradle plugin carries every contributor. A contributor is called only for an app that selected its gateway, except in the settings phase.

| The gateway needs | Contributor | Example |
|---|---|---|
| A vendor Swift package linked into the iOS app, Swift sources compiled into it, `Info.plist` entries, files in the app bundle, or a step before each Xcode build | `host-contributor`: implements `LokalGatewayHostContributor` (`gradle-plugins/host-spi`) | `gateways/razorpay-checkout/host-contributor`, `gateways/native-iap/host-contributor`, `gateways/juspay/host-contributor` |
| Something done in the Android application module, such as a vendor's Gradle plugin applied there | `host-android-contributor`: implements `LokalGatewayHostAndroidContributor` (`gradle-plugins/host-android-spi`) | `gateways/juspay/host-android-contributor` |
| A Maven repository, or anything else in the settings phase | `settings-contributor`: implements Core's `SdkSettingsContributor` | `gateways/juspay/settings-contributor` |

An iOS contributor returns what it needs as Core's `HostContribution` types and writes nothing into the app's Swift package itself: Core's plugin owns that one package and merges every SDK's needs into it. `RazorpayHostContributor.kt`:

```kotlin
class RazorpayHostContributor : LokalGatewayHostContributor {

    override val module = OWNED_MODULE

    override fun contribute(target: Project, dependency: Dependency): List<HostContribution> =
        listOf(
            VendorPackage(
                url = "https://github.com/razorpay/razorpay-pod",
                exactVersion = VENDOR_SDK_VERSION,
                packageName = "razorpay-pod",
                productName = "RazorpayCheckout",
            ),
        )
}
```

To add one, copy `gateways/razorpay-checkout/host-contributor/` and:

- Set `group` to one of the gateway's own, as `com.lokalapps.sdk.payment.razorpay` is, because every contributor's artifact is named `host-contributor`.
- Keep `registerOwnedModuleTask`. It writes `OWNED_MODULE`, the parent project's name, which is how the plugin matches the contributor to the selected gateway.
- Keep `registerVendorVersionTask` with `asActual = false`, reading the same `gradle/libs.versions.toml` entry as the gateway's cinterop.
- Name the class in `src/main/resources/META-INF/services/com.lokalapps.sdk.payment.host.LokalGatewayHostContributor`.
- Add `include(":gateways:<gateway>:host-contributor")` to `settings.gradle.kts`.
- Add `implementation(project(":gateways:<gateway>:host-contributor"))` to `gradle-plugins/payment-plugin/build.gradle.kts`.

The other two kinds are added the same way, each with a group of the gateway's own and its own service file: `META-INF/services/com.lokalapps.sdk.payment.host.LokalGatewayHostAndroidContributor`, or `META-INF/services/com.lokalapps.sdk.core.buildtools.SdkSettingsContributor`.

Payment's plugin jar is on the app's settings classpath, and so is every contributor. Two things follow:

- A contributor depends only on what generic repositories serve. One whose job is to add a vendor's repository can't need that repository to load.
- A settings contributor always runs, because the settings phase can't see which gateways the app selected. It may add only what does no harm to an app without the gateway, such as a repository.

### 10. Setup from the app (only when needed)

Most gateways need nothing from the app at run time. One that does, such as `juspay` with its init payload, still registers through its start-up hooks. It adds:

- A public `object` with the one call the app makes, which passes it on to the internal handler. `JuspaySdk.configure(initPayload, tenantId)` is the example (`gateways/juspay`, `JuspaySdk.kt`). Don't make the handler public for this.
- A `readiness()` override that returns `GatewayReadiness.NotReady(reasonCode, reasonMessage)` until the call has been made. `gatewayStatus()` then lists the gateway as unavailable with that reason, and a payment gets a `Failure` with that code.

The public object is public API: it is in the module's API files, and the rules in [step 12](#12-commit-the-api-files) hold for it.

At build time, the SDK decides everything it can. Don't add a Gradle property or any other switch the app must set for the SDK to decide something. The exception is a value only the app can know: Juspay's contributors read the app's Juspay client id from the `juspayClientId` Gradle property, and fail the build with what to set when it is missing.

### 11. Tests

Each gateway has a `commonTest` source set. Core's producer plugin fails `check` and every publish for a module with no `@Test` (`validateLokalProducer`).

`commonTest` has `kotlin-test` and Core's test kit without declaring them, and `:test-kit` on top:

| From | What |
|---|---|
| Core's test kit (`com.lokalapps.sdk.core.testkit`) | `runSdkTest`, which runs a coroutine test with a `RecordingLogger` installed; `assertWireKeys`; `jsonOf`, `jsonObjectOf` |
| `:test-kit` (`com.lokalapps.sdk.payment.testkit`) | Assertions on what was logged: `assertSingleNonFatal(code)`, `assertNoNonFatals()`, `assertNothingLogged(secret)`, `assertEntryCount(n)` |

Test what the module decides. The existing gateways test three things:

- The result mapping. `RazorpayResultMapperTest` (`gateways/razorpay-checkout`) checks that the cancel code maps to `Cancelled` and another code to `Failure`, holds the cancel code as a literal, and checks the keys of the success data:

  ```kotlin
  @Test
  fun `success carries exactly the keys Razorpay's verify API expects`() {
      val result = razorpaySuccess(paymentId = "pay_1", orderId = "order_1", signature = "sig_1")

      assertIs<PaymentResult.Success>(result)
      assertWireKeys(result.gatewayData, "razorpay_payment_id", "razorpay_order_id", "razorpay_signature")
  }
  ```

- The config. `UpiIntentConfigTest` (`gateways/upi-intent`) decodes the way `shared` does, and checks the keys, the optional fields and that an unknown field is ignored:

  ```kotlin
  private fun decode(json: String) = lenientJson.decodeFromString(UpiIntentConfig.serializer(), json)

  @Test
  fun `tolerates unknown sibling fields from the backend`() {
      val config = decode("""{"intent_url":"upi://pay","order_row_id":42,"experiment":{"b":"c"}}""")

      assertEquals("upi://pay", config.intentUrl)
  }
  ```

- The listener, without the vendor SDK. `JuspayResultListenerTest` (`gateways/juspay`) builds a real `GatewayResultScope` with `gatewayCallbackFlow`, calls the listener's callbacks, and checks the events that come out, such as a second result being dropped. For this the listener is a top-level function on `GatewayResultScope`, not an object inside `handle`.

Run a module's tests with `allTests`: the common tests on the Android host and on the iOS simulator. A module with `skipIosTestBinaries` runs them on the Android host only, so keep what you test in `commonMain`.

```sh
cd kmp/sdk
./gradlew :gateways:<gateway>:allTests
```

`scripts/mutation-check.sh` checks that tests can fail. Each entry breaks one line of production code, runs the test that should catch it, and puts the line back. A row that says `NOT CAUGHT` is a test that passes whether the code is right or wrong. Add an entry for the line your mapping depends on most, such as the cancel code, and run it from `kmp/sdk/`. It runs Gradle once for each entry:

```sh
bash scripts/mutation-check.sh
```

### 12. Commit the API files

Each published Kotlin Multiplatform module keeps its public API in two files: `api/<module>.klib.api` and `api/android/<module>.api`. `checkKotlinAbi` fails when the code and the files disagree. `test-kit` keeps none, because it is never published.

A new gateway module commits its own two files. Write them, read them, and commit them with the module:

```sh
./gradlew updateKotlinAbi
```

```sh
./gradlew checkKotlinAbi
```

Run these two on their own. They can't be combined with `build` or `check` in one Gradle invocation.

For a gateway like `upi-intent` the files hold the generated `SdkInfo` object and, on Android, the start-up class. Anything else, apart from a setup object (step 10), is public by accident: make it `internal`. `shared`'s files gain the new `PaymentGateway` entry.

CI compares these files with the last final release's, and a removed or changed line fails. So for what is public:

- After `1.0.0`, a public data class never gains a field without a new major version. A new field changes its constructor, `copy` and `componentN`, so it is a changed line, not an added one. This holds for a data class a gateway makes public, and for `shared`'s, such as `GatewayMetadata`.
- Enums and sealed types an app receives may grow.

[CONTRIBUTING.md](../../../CONTRIBUTING.md#the-public-api) has the rest: what counts as a break, and how the version follows from it.

### 13. The demo and the React Native package

The demo (`kmp/compose-consumer/`) is a Gradle build of its own that takes the SDK from Maven Local. Publish first, from `kmp/sdk/`:

```sh
./gradlew publishToMavenLocal
```

Then, in `kmp/compose-consumer/composeApp/`:

- Add the `LokalGateway` entry to `gateways` in `build.gradle.kts`.
- Add a sample order to `src/commonMain/kotlin/com/lokalapps/sdk/payment/demo/SampleOrders.kt`, with made-up values only: no real key, id or order.
- Add a `PaymentDemo` entry to `paymentDemos` in `src/commonMain/kotlin/com/lokalapps/sdk/payment/demo/domain/PaymentConsoleModels.kt`.

The React Native package (`react-native/lokal-payment-expo-sdk/`) needs no change for a gateway with no call of its own. It keeps no list of gateways: its config plugin passes the codes in the app's `app.json` to Gradle, and the package's `kmp/lokal-sdk.gradle.kts` matches each against the `LokalGateway` entries by name, in lower case. That is why the `LokalGateway` entry takes the `PaymentGateway` entry's name.

A gateway with a setup call (step 10) adds a bridge for it, as `juspay` has. These paths are inside the package:

- A folder `kmp/optional-bridges/<gateway>/` with two variants of one Kotlin function: `available` calls the gateway's public object, and `unavailable` fails with `gateway_not_included`. `kmp/optional-bridges/README.md` describes them.
- One `kotlin.srcDir(optionalBridgeDir(LokalGateway.<ENTRY>))` line in `kmp/lokal-sdk.gradle.kts`, which compiles the variant that matches the app's selection.
- The function in the package's native modules (`android/`, `ios/`) and in `index.js` and `index.d.ts`. The package's JS API is kept in `api/react-native-payment.api`: update it with `npm --workspace @lokal-dev/react-native-payment run api:update`, from `react-native/`.
- For a build-time value only the app knows, an option in `plugin/src/options.ts` that the config plugin writes as a Gradle property, as `juspay.clientId` is.

The package's demo app lists gateways in `react-native/expo-consumer/app.json` and `react-native/expo-consumer/src/data/demoData.js`. Add the gateway to the docs that list every gateway too.

## A gateway on one platform

Payment's plugin adds each selected gateway to the app's `commonMain`, so every gateway module declares both iOS targets and the Android target, whatever it supports. On the platform it doesn't support, the module registers the gateway as unavailable. `gatewayStatus()` then lists it with the reason, and a payment gets a `Failure` with that reason code.

### Android only

`gateways/razorpay-customui`. The handler, the Activity and the start-up class are in `androidMain`, with no `expect` client. The config and the result mapping stay in `commonMain`. `iosMain` holds one file, `RazorpayCustomUiEagerInit.kt`:

```kotlin
@Suppress("DEPRECATION", "unused")
@EagerInitialization
private val eagerUnavailableRegistration = LokalPaymentSdk.registerUnavailable(
    gateway = PaymentGateway.RAZORPAY_CUSTOM_UI,
    reasonCode = "unsupported_platform",
    reasonMessage = "Razorpay Custom UI is Android-only; not available on iOS.",
    metadata = GatewayMetadata(moduleVersion = MODULE_VERSION, vendorSdkVersion = "unsupported"),
)
```

### iOS only

`gateways/native-iap`. The handler and the client are in `iosMain`, started by the usual `@EagerInitialization` property. On Android, the start-up class registers the gateway as unavailable and returns nothing (`NativeIapUnavailableInitializer.kt`):

```kotlin
class NativeIapUnavailableInitializer : SdkInitializer<Unit>() {

    override fun start(context: Context) {
        LokalPaymentSdk.registerUnavailable(
            gateway = PaymentGateway.NATIVE_IAP,
            reasonCode = "unsupported_platform",
            reasonMessage = "In-app purchase isn't supported on Android.",
            metadata = GatewayMetadata(moduleVersion = MODULE_VERSION, vendorSdkVersion = "unsupported"),
        )
    }

    /** Declared on the hook itself, not inherited: AndroidX Startup's lint reads it from this class. */
    override fun dependencies(): List<Class<out Initializer<*>>> = emptyList()
}
```

It is declared in the manifest like any start-up class. The config and the result mapping are in `commonMain`, so their tests run on the Android host.

### A Swift bridge

Kotlin's cinterop reads Objective-C headers, so it can't call an API that exists only in Swift, such as StoreKit 2. `native-iap` keeps a small Swift file of its own, `ios/NativeIapBridge/NativeIapBridge.swift`, which wraps StoreKit behind `@objc` classes with completion handlers. It reaches the app in two halves:

| Where | What happens |
|---|---|
| The SDK's build | The task `generateNativeIapBridgeInterface` runs `swiftc` to write the file's Objective-C header and a module map, and nothing else. The cinterop (`src/nativeInterop/cinterop/NativeIapBridge.def`) binds `iosMain` to that header. It needs a Mac with Xcode |
| Publishing | `registerIosPodSourcePublication(podDir = "ios/NativeIapBridge")`, from `buildSrc`, publishes the Swift file with the module as a jar with the classifier `iossrc` |
| The app's build | `NativeIapHostContributor` unpacks that jar and returns a `SourceTarget` linked against `StoreKit`, so the Swift is compiled into the app's Swift package |

An app that selects the gateway writes no Swift. Since no binary is built in the SDK's build, the module sets `skipIosTestBinaries`, as a gateway with a vendor framework does.

Kotlin sees the cases of a Swift `@objc enum` as top-level constants in the cinterop package: `NativeIapOutcomeSuccess`, not `NativeIapOutcome.success`. Import each one.

## Rules

1. Don't change `LokalPaymentSdk`, and add no branch for one gateway anywhere in `shared`. The only change a gateway makes to `shared` is its `PaymentGateway` entry (step 1). `shared` has to work with any set of gateways, including none.
2. No Compose or Compose Multiplatform dependency in any SDK module, directly or through another dependency. An app that doesn't use Compose would have to take it to make a payment. Draw with Views and UIKit. A demo app may use Compose.
3. The vendor SDK is an `implementation` dependency of the gateway, never `api`. No public type of the gateway shows a vendor type, so an app needs none on its compile classpath. `juspay` uses `compileOnly`, because a Gradle plugin of the vendor's puts the SDK in the app.
4. No network calls in a gateway module. The SDK neither creates an order nor verifies a payment: it takes the backend's order and gives back the gateway's data for the app to send to its backend.
5. What the backend sends for the vendor SDK goes to the vendor SDK as it came. Don't read into it or reshape it, and declare only the outer fields the module needs. The backend can then change that data with no SDK release.
6. Decide between a cancel and a failure in the result mapping, with the gateway's own code. Never hardcode another gateway's code: the codes differ, and an app shows a cancel and a failure differently.
7. One result for each payment, sent with `sendTerminal` from `handle`. Don't write `pay`, and don't build a flow of your own. `TypedPaymentGatewayHandler` is what turns a bad config into a `Failure` and drops a second result.
8. An app never implements a gateway's callback interface. The module owns the Activity or the delegate the vendor SDK reports to, so an app's only calls are `LokalPaymentSdk.pay` and, for a gateway that needs one, its setup call.
9. Names differ between modules: the Android namespace, the Kotlin package, and the package the build's generated constants go to. Two files with one name in one package compile to the same class on Android. On iOS, the app's framework holds every selected gateway, and the linker refuses two top-level declarations with one package and name. Give the module a package of its own.
10. A gateway's code is the one the app's backend sends, not a name chosen here.
11. No `Log` call, no UIKit and no reading of files in a handler's `init` block or in a start-up hook. They run while the app starts, and on iOS before `main()`. Log from `handle` and from callbacks.
12. Commit the module's API files, and keep out of them what an app doesn't need. Marked API (`@PaymentModuleApi`) may change in any release. Public API may not: see step 12.
13. No Gradle property or other switch the app must set for the SDK to decide something at build time. The exception is a value only the app can know, such as a merchant's client id.

## Check your work

From `kmp/sdk/`:

```sh
./gradlew test allTests
```

```sh
./gradlew checkKotlinAbi
```

`test` runs the Gradle plugins' tests, and `allTests` every module's common tests, on the Android host and the iOS simulator. Without a Mac, `./gradlew :gateways:<gateway>:testAndroidHostTest` runs the Android half.

Then run a real payment in the demo, on Android and on iOS, with an order from your own test account:

- The gateway is in `LokalPaymentSdk.gatewayStatus().available`, on each platform it supports, with the right versions in its metadata. On a platform it doesn't support, it is in `unavailable` with its reason.
- A payment that goes through ends in `Success`, with the keys your backend expects in the gateway data. Check this on iOS as well as Android: the two read the vendor's result with different code.
- Dismissing the payment ends in `Cancelled`, not `Failure`.
- A payment the gateway refuses ends in `Failure`, with the vendor's code.
- On Android, with "Don't keep activities" on, a payment whose screen is destroyed ends in `Pending`, and the next payment starts.
