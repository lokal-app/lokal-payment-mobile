# Calling Payment from the app

The Kotlin an app writes to start a payment and handle its result, in a Kotlin Multiplatform app with a Compose Multiplatform UI. It assumes the build is set up: see [`integrating-the-sdk.md`](integrating-the-sdk.md), or its checklist, [`host-integration-runbook.md`](host-integration-runbook.md). A React Native app uses the JavaScript API instead: see [`react-native/lokal-payment-expo-sdk/README.md`](../../../react-native/lokal-payment-expo-sdk/README.md).

The snippets follow the demo app, [`kmp/compose-consumer/`](../../compose-consumer/README.md). Its calls into the SDK are in [`PaymentConsoleState.kt`](../../compose-consumer/composeApp/src/commonMain/kotlin/com/lokalapps/sdk/payment/demo/domain/PaymentConsoleState.kt).

## What the app does and what Payment does

Payment makes no call to the app's backend. The app does these, in order:

1. Starts one collector of `LokalPaymentSdk.paymentEvents`, before any payment.
2. Asks its backend to create an order.
3. Passes the backend's answer to `LokalPaymentSdk.pay(…)` as it arrived. Payment reads which gateway the order names and runs it.
4. Receives the result as an event, and sends the event's `resultBody()` to its backend.
5. Shows what the backend says. Only the backend's answer is final.

Payment's API is in the package `com.lokalapps.sdk.payment` and below it. All of it is listed in [`shared/api/`](../shared/api/), and Juspay's one call in [`gateways/juspay/api/`](../gateways/juspay/api/).

## Where the app starts

Payment needs no call at startup. Each gateway registers itself when the app starts, and Payment finds the current screen through Lokal Core. So the entry points are a Compose Multiplatform app's usual ones.

Android, in the application module:

```kotlin
class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { App() }
    }
}
```

`App()` is the app's own composable. The demo's Activity is an `AppCompatActivity` because Juspay needs a `FragmentActivity` on screen.

iOS, in the shared module's `iosMain`:

```kotlin
fun MainViewController(): UIViewController = ComposeUIViewController { App() }
```

And in the iOS app, which imports the framework by its `xcFrameworkName`:

```swift
import SwiftUI
import UIKit
import LokalPaymentSDKDemo

struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewController()
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}
```

## Collect events first

Every payment reports through one flow, `LokalPaymentSdk.paymentEvents`. Events aren't replayed: one sent while nothing collects is lost. So start one collector that lives as long as the app, or as long as the user is signed in, before any screen can start a payment. Don't start it in the payment screen, or just before `pay`.

```kotlin
import com.lokalapps.sdk.payment.LokalPaymentSdk
import com.lokalapps.sdk.payment.model.LokalPaymentEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

class PaymentCoordinator(private val scope: CoroutineScope) {

    fun start() {
        // Undispatched, so the collector is subscribed before start() returns: launched the usual way it
        // only would be once the scope got round to it, and a payment started meanwhile would lose its events.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            LokalPaymentSdk.paymentEvents.collect { event ->
                try {
                    handle(event)
                } catch (e: Exception) {
                    reportHandlingFailure(event, e)
                }
            }
        }
    }

    private fun handle(event: LokalPaymentEvent) {
        // See "Handle an event" below.
    }
}
```

- **Catch what the handling can throw.** An exception that leaves `collect` ends the collector, and every later event is lost.
- **Keep the handling short.** While the collector is busy, the next event waits. Start a network call in its own coroutine.

## Start a payment

`pay` takes the order the backend created. Pass it as a `JsonElement`, or as JSON text when the app's networking doesn't use `kotlinx.serialization`:

```kotlin
import com.lokalapps.sdk.payment.LokalPaymentSdk
import com.lokalapps.sdk.payment.ThrowsInvalidPaymentOrder
import com.lokalapps.sdk.payment.model.InvalidPaymentOrderJsonException

@OptIn(ThrowsInvalidPaymentOrder::class)
fun startPayment(orderResponseJson: String): String? =
    try {
        LokalPaymentSdk.pay(orderJson = orderResponseJson)
    } catch (e: InvalidPaymentOrderJsonException) {
        showOrderError(e.message)
        null
    }
```

`pay` throws when the order isn't one it can start (see the list below). Kotlin doesn't make a caller catch an exception, so a call to `pay` compiles only in a function that opts in with `@OptIn(ThrowsInvalidPaymentOrder::class)`; the build's message says so. The opt-in is the reminder to write the `try`: the compiler checks the annotation, not the `catch`. Swift needs no annotation, since it has to call `pay` with `try`.

The order is a JSON object with these fields:

| Field | Type | What it is |
|---|---|---|
| `payment_order_id` | string, required | The backend's id for the order. Every event carries it back. |
| `gateway_checkout` | string, required | Which gateway runs the payment: `razorpay_checkout`, `razorpay_custom_ui`, `upi_intent`, `juspay`, `web_checkout` or `native_iap`. |
| `gateway_checkout_config` | object, required | What that gateway needs. Payment doesn't read it; the gateway's module does. |
| `metadata` | object or null, optional | Anything the app wants back. Every event carries it unchanged, and no gateway sees it. |

Other fields at the root are ignored, so the backend's whole response can be passed when the order is its root. The demo's [`SampleOrders.kt`](../../compose-consumer/composeApp/src/commonMain/kotlin/com/lokalapps/sdk/payment/demo/SampleOrders.kt) has a made-up order for each gateway.

- **`pay` returns at once, with an operation id.** It's a UUID string for this one attempt. It doesn't mean the gateway accepted the payment or showed anything. What happens next arrives on `paymentEvents`, each event with the same `operationId`.
- **An order that isn't valid throws `InvalidPaymentOrderJsonException`.** That covers malformed JSON, a root that isn't an object, a missing or wrongly typed field, and an unknown `gateway_checkout`. It means the backend's response is wrong, so it's thrown and not reported as an event. The message names the field.
- **A known gateway that can't run is reported as an event,** a failure, not thrown: one whose module isn't in the app's build, or one that isn't ready.
- **The app stops a second tap.** Payment doesn't refuse a `pay` while another is running. Disable the button until the result arrives. The backend is what keeps one order from being paid twice.
- **An event can arrive before `pay` has returned its id.** Keep each attempt's state by the event's `operationId`, and don't drop an event whose id isn't stored yet.

## Handle an event

A `LokalPaymentEvent` has:

| Property | What it is |
|---|---|
| `operationId` | The id `pay` returned for this attempt. |
| `paymentOrderId` | The order's `payment_order_id`. |
| `gateway` | The gateway that ran, a `PaymentGateway`. Its `code` is the order's `gateway_checkout`. |
| `event` | What happened, a `PaymentGatewayEvent`: one of the six below. |
| `metadata` | The order's `metadata`, or null. |

```kotlin
import com.lokalapps.sdk.payment.model.LokalPaymentEvent
import com.lokalapps.sdk.payment.model.PaymentGatewayEvent.GatewayUi
import com.lokalapps.sdk.payment.model.PaymentGatewayEvent.PaymentResult

private fun handle(payment: LokalPaymentEvent) {
    // Every result goes to the backend as Payment built it. Null for the two UI events.
    // A failed request is caught here: thrown out of the launch, it would cancel the scope, and with it the
    // collector, so no later event would arrive.
    payment.resultBody()?.let { body ->
        scope.launch {
            try {
                postResultToBackend(body)
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                onBackendPostFailed(payment.paymentOrderId, error)
            }
        }
    }

    when (val event = payment.event) {
        GatewayUi.Presented -> onGatewayScreenShown(payment.operationId)
        GatewayUi.Dismissed -> onGatewayScreenGone(payment.operationId)
        is PaymentResult.Success -> showVerifying(payment.paymentOrderId)
        is PaymentResult.Pending -> pollBackend(payment.paymentOrderId)
        is PaymentResult.Cancelled -> showCancelled(event.reason)
        is PaymentResult.Failure -> showFailed(event.code, event.message)
    }
}
```

| Event | What it means | What it carries |
|---|---|---|
| `GatewayUi.Presented` | The gateway's own screen has taken over. Hide the app's "please wait". | Nothing |
| `GatewayUi.Dismissed` | The gateway's screen is gone. It comes just before the result, and only after a `Presented`. | Nothing |
| `PaymentResult.Success` | The gateway reported success. The backend still has to confirm it. | `gatewayData`, the gateway's own result |
| `PaymentResult.Pending` | The outcome isn't known on the phone, for example after a UPI app was opened. Ask the backend until it knows. | `gatewayData` |
| `PaymentResult.Cancelled` | The payment was cancelled, usually by the user closing the gateway's screen. Not an error. | `reason`: `CancelReason.USER_DISMISSED` or `UNKNOWN` |
| `PaymentResult.Failure` | The attempt failed. | `message`, `code` when there is one, `gatewayData` when the gateway gave any |

Each `pay` ends with exactly one `PaymentResult`. `Presented` comes at most once, and a payment that fails early may send neither UI event.

Show failures from `code` and `message`, not by reading `gatewayData`: its shape is the gateway's own and differs from one gateway to the next. Codes Payment itself sets:

| `code` | When |
|---|---|
| `unsupported_gateway` | The order names a gateway whose module isn't in the app's build. |
| `unsupported_platform` | The gateway is in the build but doesn't work on this platform: Razorpay Custom UI on iOS, in-app purchase on Android. |
| `bad_gateway_config` | `gateway_checkout_config` isn't what the gateway expects. |
| `juspay_not_initialized` | A Juspay payment before `JuspaySdk.configure` was called. |
| `juspay_initiate_failed` | A Juspay payment while Juspay's last initiate stands failed: it couldn't start with the init payload it was given. |
| `initiate_failed` | A Juspay payment that was waiting for an initiate, which then failed. |
| `juspay_activity_unavailable` | Android: no `FragmentActivity` on screen for Juspay. |
| `payment_flow_failed` | The gateway's code threw. |
| `gateway_flow_completed_without_result` | The gateway ended without reporting a result. |

Any other code is the gateway's own.

## Send the result to the backend

`resultBody()` builds the JSON object to send to the backend for a result. Send it unchanged. Payment builds it and never sends it. `resultBodyJson()` gives the same body as text.

```json
{
  "payment_order_id": "order-0001",
  "gateway_checkout": "razorpay_checkout",
  "status": "success",
  "gateway_checkout_data": {
    "razorpay_payment_id": "pay_EXAMPLE0000001",
    "razorpay_order_id": "order_EXAMPLE0000001",
    "razorpay_signature": "example-signature"
  },
  "metadata": { "source": "checkout_screen" }
}
```

`payment_order_id`, `gateway_checkout` and `status` are always there. The rest depend on the status:

| `status` | Other keys |
|---|---|
| `success` | `gateway_checkout_data` |
| `pending` | `gateway_checkout_data` |
| `failure` | `failure_message`; `failure_code` and `gateway_checkout_data` when the result has them |
| `cancelled` | `cancel_reason`: `user_dismissed` or `unknown` |

`metadata` is added when the order had one. A key that doesn't apply is left out, not sent as null.

What the phone saw is not the payment's final state. A payment can succeed at the bank after the phone saw a failure, so the backend decides, from what it gets here and from the gateway.

## Which gateways can pay

```kotlin
val report = LokalPaymentSdk.gatewayStatus()
val canPayWithJuspay = report.available.any { it.gateway == PaymentGateway.JUSPAY }
```

`gatewayStatus()` returns a `GatewayStatusReport`:

| Property | What it is |
|---|---|
| `paymentSdkVersion` | Payment's version, the same as `LokalPaymentSdk.VERSION`. |
| `available` | The gateways that can take a payment now, each with its `metadata`: the module's version and the vendor SDK's version. |
| `unavailable` | The gateways that are in the build and can't pay now, each with a `reasonCode` and a `reasonMessage`: one the platform doesn't support, or Juspay before `configure`. |

A gateway whose module isn't in the build is in neither list. Offer a payment option only when its gateway is under `available`. Call `gatewayStatus()` again when it matters, such as after `JuspaySdk.configure`: a gateway can become ready while the app runs.

`report.toJson()` gives the whole report as JSON text, with the backend's keys, to send to the backend or put in a log:

```json
{
  "payment_sdk_version": "1.0.0",
  "available": [
    { "gateway_checkout": "upi_intent", "metadata": { "module_version": "1.0.0", "vendor_sdk_version": "none" } }
  ],
  "unavailable": [
    { "gateway_checkout": "native_iap", "reason_code": "unsupported_platform", "reason_message": "In-app purchase isn't supported on Android.",
      "metadata": { "module_version": "1.0.0", "vendor_sdk_version": "unsupported" } }
  ]
}
```

A gateway's `metadata` has `extras` only when the gateway gives some, and the keys inside `extras` are the gateway's own.

## The UPI apps on the phone

```kotlin
import com.lokalapps.sdk.payment.upi.UpiApp
import com.lokalapps.sdk.payment.upi.toJsonArray

val apps: List<UpiApp> = LokalPaymentSdk.installedUpiApps()
val forBackend: JsonArray = apps.toJsonArray()
```

`installedUpiApps()` lists the UPI apps installed, for an app that shows its own list or decides whether to offer UPI at all. A `UpiApp` has:

| Property | JSON key | Android | iOS |
|---|---|---|---|
| `displayName` | `display_name` | The app's own label | The name in Payment's list of known apps |
| `packageName` | `package_name` | The app's package | null |
| `urlScheme` | `url_scheme` | null | The start of the app's own UPI link, such as `phonepe://` or `tez://upi/` |
| `supports` | `supports` | `pay`, and `mandate` when the app handles `upi://mandate` | `pay`, and `mandate` for the apps Payment knows take it |

- **Android** asks the system which apps handle `upi://pay`, so it finds every UPI app.
- **iOS** can't list apps. It checks a fixed list of known UPI apps, and finds one only when the app's `Info.plist` lists its URL scheme under `LSApplicationQueriesSchemes`. The build adds those schemes when `infoPlist` is set ([the guide](integrating-the-sdk.md#upi-apps-on-ios)).
- **An empty list** means no UPI app was found, or that it couldn't look.

For an app that draws its own list, a `UpiApp` gives its launcher icon three ways:

| Call | From | Gives |
|---|---|---|
| `loadIconPng()` | Shared code | The icon as the bytes of a square PNG |
| `iconFileUri()` | Shared code | That PNG written to the app's cache, as the file's `file://` URI |
| `loadIcon()` | Android code only | The icon as a `Drawable` |

```kotlin
import com.lokalapps.sdk.payment.upi.loadIconPng

val png: ByteArray? = apps.firstOrNull()?.loadIconPng()
```

Each is null when there is no icon to give. That is always so on iOS, which can't read another app's icon: an app shows logos of its own there. On Android it is null for an app that is no longer installed, and for a package that isn't a UPI app. The icon isn't a property of `UpiApp`, so the list that goes to the backend carries no image.

`List<UpiApp>.toJsonArray()` gives the list with the JSON keys above, to send to the backend as it is:

```json
[
  { "display_name": "PhonePe", "package_name": "com.phonepe.app", "url_scheme": null, "supports": ["pay", "mandate"] }
]
```

The UPI intent gateway's order can name the apps its chooser may offer, in `allowed_apps` of `gateway_checkout_config`. An entry there takes `display_name`, `package_name` and `url_scheme` too, with the same meaning, and `logo_url`. So the backend can put an app from this list into `allowed_apps` unchanged. The chooser shows the entry's `display_name` when it has one.

## Juspay

Juspay has one call of its own. Make it once, early, on both platforms, with the init payload the app's backend gives for Juspay:

```kotlin
import com.lokalapps.sdk.payment.juspay.JuspaySdk

JuspaySdk.configure(initPayload)
```

- **`initPayload` is a `JsonElement`, and must be a JSON object.** Anything else is logged and ignored.
- **The app passes no client id.** It comes from the build's `juspayClientId` property ([the guide](integrating-the-sdk.md#juspay)).
- **`tenantId` is a second, optional parameter.** It defaults to `juspayindia`, and only the first call's value is used.
- **Until `configure` has run,** `gatewayStatus()` lists Juspay as unavailable with `juspay_not_initialized`, and a Juspay payment fails with that code.
- **Juspay initiates in the background,** and `configure` returns before it has. `gatewayStatus()` lists Juspay as available meanwhile, and a payment started then waits for the initiate.
- **When the initiate fails,** `gatewayStatus()` lists Juspay as unavailable with `juspay_initiate_failed`, and a Juspay payment fails with that code. Juspay can also give no answer at all, as it does for an init payload it can't use: after 30 seconds of that the initiate counts as failed. A payment that was waiting for it fails with `initiate_failed`.
- **Calling it again is safe.** It refreshes the payload Juspay holds, and starts a new initiate when the last one failed. On Android one also starts each time the app's screen comes back to the front. Juspay is available again once one succeeds, which is after `configure` has returned: call `gatewayStatus()` again later to see it.
- **`JuspaySdk` exists only in a build that includes Juspay.** An app that builds both with and without it keeps this call where the other build doesn't compile it, as the demo does in `composeApp/src/optional/juspay/`.

## Logs

Payment logs through Lokal Core's `Log`, as every Lokal SDK does. The app installs one logger for all of them:

```kotlin
import com.lokalapps.sdk.core.logging.Log
import com.lokalapps.sdk.core.logging.LokalLogger

Log.setLogger(appLogger) // an implementation of LokalLogger
```

`LokalLogger` has `d`, `i`, `w`, `e` and `nonFatal`. Send `nonFatal` to the app's crash reporter: Payment reports there what shouldn't happen, such as an order the backend built wrongly.

The order passed to `pay` and each result body are logged at debug level only, because they can hold customer details. Keep debug lines out of a release build's logs.

## What to send to the backend

Three things Payment gives an app are meant for its backend, already with the backend's keys. Send them as they are:

| What | Kotlin | React Native |
|---|---|---|
| A payment's result, for the results API | `event.resultBody()`, a `JsonObject` (`resultBodyJson()` as text) | `event.resultBody` |
| The gateway status report | `report.toJson()`, JSON text | `await LokalPayment.gatewayStatusJson()`, an object |
| The UPI apps on the phone | `apps.toJsonArray()`, a `JsonArray` | `await LokalPayment.installedUpiAppsJson()`, an array |

Each gives the same keys on both, because Kotlin makes all three: the React Native package calls these Kotlin functions in native code and hands the app what they return, parsed. `kmp/sdk/shared/src/androidHostTest/backend-json.json` shows the last two in full, and a test holds Kotlin to it.

## JSON helpers

| Function | Where | What it does |
|---|---|---|
| `List<UpiApp>.toJsonArray()` | Common code | The UPI apps as a `JsonArray`, with the backend's keys. |
| `T.toJsonObject()` | Common code | Any `@Serializable` value as a `JsonObject`, one `UpiApp` for example. It's an inline function, and the value must encode to a JSON object. |
| `JsonObject.toOrgJson()` | Android only | The object as an `org.json.JSONObject`. |
| `JsonObject.toPlainMap()` | iOS only | The object as a `Map<Any?, Any?>` built by Foundation, which bridges to an `NSDictionary`. |
| `PaymentResult.describeForLog()` | Common code | A result as one line of text, with the gateway's whole data. For debug logs only. |

`toJsonArray` is in `com.lokalapps.sdk.payment.upi`, `describeForLog` in `com.lokalapps.sdk.payment.model`, and the other three in `com.lokalapps.sdk.payment.json`.

## What an app can't use

Some of Payment's API exists only for its own gateway modules and is marked `@PaymentModuleApi`: the gateway contract, the registration calls, and the web view module. Using it in an app is a compile error, and it can change in any release. An app needs none of it. To add a gateway, see [`adding-a-new-gateway.md`](adding-a-new-gateway.md).
