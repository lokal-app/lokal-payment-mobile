# Bridge API, data, events, and logging

## 1. Public API surface

[`index.js`](../lokal-payment-expo-sdk/index.js) loads one Expo module:

```js
requireNativeModule('LokalPayment')
```

| JavaScript API | Native call | Meaning |
|---|---|---|
| `pay(order)` | `LokalPayment.pay` | Start a payment from the backend's order object; resolves with operation ID |
| `gatewayStatus()` | `LokalPayment.gatewayStatus` | Report compiled/registered gateway availability |
| `installedUpiApps()` | `LokalPayment.installedUpiApps` | Return platform-discovered UPI applications |
| `gatewayStatusJson()` | `LokalPayment.gatewayStatusJson` | The status report as the Kotlin SDK's JSON text, parsed in the package's JS |
| `installedUpiAppsJson()` | `LokalPayment.installedUpiAppsJson` | The UPI apps as the Kotlin SDK's JSON text, parsed in the package's JS |
| `upiAppIcon(app)` | `LokalPayment.upiAppIcon` | A UPI app's launcher icon as the `file://` URI of a PNG in the app's cache, for an entry of either UPI app list. The Kotlin SDK's `UpiApp.iconFileUri()` makes it; `null` on iOS |
| `juspayConfigure(payload, tenantId)` | `LokalPayment.juspayConfigure` | Configure optional Juspay integration on the main queue |
| `addListener(...)` | `onPaymentEvent` | Observe UI and payment-result events |

`gatewayStatusJson()` and `installedUpiAppsJson()` are what an app sends to its backend. The Kotlin SDK makes the JSON, in native code, so one backend serves both kinds of app and the package's JavaScript names none of the keys:

| JavaScript API | Made by Kotlin's | Resolves with |
|---|---|---|
| `gatewayStatusJson()` | `GatewayStatusReport.toJson()` | The status report with snake_case keys (`payment_sdk_version`, `reason_code`, …), as an object |
| `installedUpiAppsJson()` | `List<UpiApp>.toJsonArray()` | The UPI apps on the phone with snake_case keys, as an array |

Each reads the SDK again when called, so call it when sending. To send some of the UPI apps, filter the array.

A payment's result works the same way: each terminal event already carries `resultBody`, built by the Kotlin SDK.

[`index.d.ts`](../lokal-payment-expo-sdk/index.d.ts) is the consumer contract. The KMP API remains the domain authority behind it. Logging is not part of this surface: it comes from `@lokal-dev/react-native-core` (section 6).

### `juspayConfigure()`

- Call it once, at startup or after login, with the backend's initiate payload.
- Repeat calls are safe. They replace the cached init payload, and start HyperSDK again only when it isn't running, such as after its last initiate failed.
- `tenantId` is taken from the first call only. Later values are ignored.
- The Promise resolving means the payload was accepted, not that HyperSDK is ready: initiation continues in the background, and on Android it waits for a visible Activity. A `pay()` made meanwhile is queued behind it. After the first call, `gatewayStatus()` lists Juspay as available, until an initiate fails or gets no answer for 30 seconds. Juspay is then unavailable with `juspay_initiate_failed`, until a later initiate succeeds. Calling `juspayConfigure()` again starts one, and its Promise resolves before that initiate ends, so read `gatewayStatus()` again later.

## 2. Data boundary strategy

Shapes the bridge produces are Expo records, not untyped maps:

- `GatewayStatusReportRecord`
- `AvailableGatewayRecord` / `UnavailableGatewayRecord`
- `UpiAppRecord`
- `LokalPaymentEventRecord`
- `PaymentGatewayEventRecord`

Dynamic fields such as gateway configuration, gateway data, metadata, and extras remain dictionary/record values because every gateway can define different keys.

```mermaid
flowchart LR
    JS[JS object] --> Text[JSON text from the JS wrapper]
    Text --> Model[KMP parser and model]
    Model --> SDK[LokalPaymentSdk]
    SDK --> Event[KMP event]
    Event --> OutRecord[Expo event Record]
    OutRecord --> JS
```

This avoids two bad extremes: exposing JSON strings to application developers, or duplicating every KMP domain model and validation rule inside the bridge.

## 3. Payment-order conversion

The order is the backend's create-order response, passed through JS untouched; the KMP SDK owns and validates the envelope (`payment_order_id`, `gateway_checkout`, `gateway_checkout_config`, optional `metadata`):

- The package's JS wrapper turns the object into JSON text with Core's `bridgeJsonText` (`JSON.stringify`) from `@lokal-dev/react-native-core`.
- Android and iOS both pass that text to `LokalPaymentSdk.pay(orderJson:)`, which parses and validates it.

`juspayConfigure`'s init payload crosses the same way. The text step exists for two reasons: Expo's Android converter fails on a `null` nested inside an object (`metadata.offer_id: null`), and nested Swift dictionaries exported through Kotlin/Native cannot safely masquerade as Kotlin `JsonElement` objects. It is contained inside the package and is not visible in the JS contract: apps pass a plain object. An invalid envelope on either platform rejects the `pay()` Promise with `invalid_payment_order`.

Because the wrapper calls `JSON.stringify` before anything reaches native, an order it cannot serialise (a `BigInt` value, a circular reference) makes `pay()` throw synchronously instead of returning a rejected Promise. The same holds for `juspayConfigure`'s payload.

### Rejections

A rejected call started nothing, and no event follows it.

| Call | Code (both platforms) | When |
|---|---|---|
| `pay()` | `invalid_payment_order` | The order is not valid JSON, is not an object, or violates the envelope |
| `juspayConfigure()` | `gateway_not_included` | `juspay` is not in the app's `gateways` |

Some cases look like they should reject and do not. `pay()` resolves with an operation ID, and one `failure` event follows:

| Case | `failure` code |
|---|---|
| The order's gateway is not compiled into the app | `unsupported_gateway` (or the gateway's own reason code when it is compiled in but cannot work on this platform) |
| A Juspay order before `juspayConfigure()` | `juspay_not_initialized` |
| A Juspay order while Juspay's last initiate stands failed | `juspay_initiate_failed` |
| A Juspay order that was waiting for an initiate, which then failed | `initiate_failed` |

## 4. Payment event contract

```mermaid
stateDiagram-v2
    [*] --> Accepted: pay returns operationId
    Accepted --> UIPresented: ui_presented
    UIPresented --> UIDismissed: ui_dismissed
    Accepted --> Success: success
    Accepted --> Cancelled: cancelled
    Accepted --> Failure: failure
    Accepted --> Pending: pending
    UIDismissed --> Success: success
    UIDismissed --> Cancelled: cancelled
    UIDismissed --> Failure: failure
    UIDismissed --> Pending: pending
    Success --> [*]
    Cancelled --> [*]
    Failure --> [*]
    Pending --> [*]
```

`ui_presented` and `ui_dismissed` are lifecycle/telemetry events. Every `PaymentResult` subtype—`success`, `cancelled`, `failure`, and `pending`—is terminal for that client operation flow. Pending means the gateway has no synchronous final business outcome; it does not mean the same in-memory SDK flow remains open indefinitely.

### Ordering

- `ui_presented` arrives at most once per payment. A payment that fails before any UI appears has none.
- `ui_dismissed` only follows a `ui_presented`, and is always followed immediately by exactly one final event. The SDK sends the two together, so no result can arrive between them and none can be missing after it.
- Every `pay()` that resolved gets exactly one final event. Two exceptions remain:
  - **Process death.** The result is lost with the process. Recover through the backend by `payment_order_id`.
  - **No JS listener subscribed.** Events sent while nothing is subscribed are dropped; there is no replay (section 5).

### Where each final event comes from

| Event | Sources |
|---|---|
| `success` | The gateway reported a completed payment. A client-side signal only; the backend confirms it. |
| `cancelled` | The user dismissed the gateway's UI: Razorpay's sheet, the web checkout, an in-app purchase, the UPI app picker. Juspay's `backpressed` and `user_aborted` statuses, with reason `user_dismissed`. |
| `pending` | The outcome is unknown and the backend must resolve it. Juspay's `authorizing` and `pending_vbv`; a UPI app returning to the app, on either platform, including when it returns nothing; a payment UI destroyed mid-payment, including Juspay's Activity on Android; and the safety timeout below. |
| `failure` | The gateway reported a failure, or the SDK could not start the payment. Any Juspay status the SDK does not recognise is a `failure` whose `code` is Juspay's `errorCode`, or else the status itself, so it can be an empty string. |

**Safety timeout.** A gateway that reports nothing for 30 minutes after its flow starts is settled by the SDK as `pending`, with an empty `gateway_checkout_data`. The gateway's UI is not closed by this. A result the gateway sends later is dropped.

### `paymentOrderId` and `resultBody`

`paymentOrderId` is always the order's `payment_order_id`, passed through unchanged, on every event.

Every terminal event also carries `resultBody`, the body the app POSTs unchanged to the backend's results API. The KMP SDK builds it (`LokalPaymentEvent.resultBody()`); Android converts it with Core's `toBridgeMap()`, and iOS parses `resultBodyJson()`. It always has `payment_order_id`, `gateway_checkout` and `status` (`success`, `pending`, `failure` or `cancelled`), plus whichever of `gateway_checkout_data`, `metadata`, `cancel_reason`, `failure_code` and `failure_message` apply; keys that don't apply are omitted. It is `null` for `ui_presented`, `ui_dismissed` and `bridge_contract_error`.

- `resultBody` is present on every final event.
- `gateway_checkout_data` is always present on `success` and `pending`. On `failure` it is present only when the gateway supplied raw result data.
- `gateway_checkout_data` can be `{}` on a `pending` that carries no gateway payload: a Razorpay or Juspay payment whose UI was destroyed, a web checkout that reported pending without data, and the safety timeout.

The iOS bridge also emits `bridge_contract_error` if Kotlin introduces an event subtype that the Swift adapter does not recognize, or if an event's JSON fields can't be converted. A conversion error replaces the whole event: the app receives `bridge_contract_error` with the operation's IDs and a message, and no `resultBody`, in place of the final event. This is deliberately loud rather than misclassifying or dropping an SDK event.

## 5. Listener lifecycle

```mermaid
stateDiagram-v2
    [*] --> Idle
    Idle --> Observing: first JS listener added
    Observing --> Observing: KMP events converted and emitted
    Observing --> Idle: JS observation stops
    Idle --> Destroyed: native module destroyed
    Observing --> Destroyed: module destroyed and collector cancelled
    Destroyed --> [*]
```

Android owns a coroutine job; iOS owns a Swift `Task`. The native collector is not meant to multiply with every JS callback. Expo controls observation start/stop, and module destruction cancels the collector.

### JS reload and process death

The payment belongs to the native SDK, not to the JS that started it.

- **Reload.** A JS reload does not stop a payment: its gateway UI stays up and it runs to its final event natively.
- **No replay.** Events sent while no JS listener is subscribed are dropped. After a reload that is every event until the new JS adds its listener.
- **Old IDs.** A final event that arrives after the new JS subscribed is delivered to it, carrying the `operationId` and `paymentOrderId` of a `pay()` call the new JS never made. Match such events by `paymentOrderId`.
- **Process death.** Nothing survives it. The result is lost, so the app asks its backend for the order's state by `payment_order_id`.
- **Start `pay()` from a user action, not from an effect.** An effect can run again on remount, and React StrictMode runs effects twice in development, which starts a second payment.

## 6. Logging is Core's

Payment writes every line to Core's `Log`, a global shared by every Lokal SDK in the app, and exposes no logger of its own. The app sets one logger, once, through `@lokal-dev/react-native-core`:

```ts
import { LokalCore, LokalLogger } from '@lokal-dev/react-native-core';

const logger = LokalLogger.create();
logger.onDebug(({ message }) => console.debug(message));
logger.onInfo(({ message }) => console.info(message));
logger.onWarn(({ message }) => console.warn(message));
logger.onError(({ message, error, tag }) => console.error(tag, message, error?.description));
logger.onNonFatal(({ message, error, extras }) => reportNonFatal(message, error, extras));
LokalCore.setLogger(logger);
```

```mermaid
sequenceDiagram
    participant JS
    participant CoreModule as Core Expo module
    participant Log as Core's Log
    participant KMP as LokalPaymentSdk and gateways

    JS->>CoreModule: LokalLogger.create(), LokalCore.setLogger(logger)
    CoreModule->>Log: setLogger(native LokalLogger)
    KMP->>Log: Log.i { "opening checkout" }
    Log->>CoreModule: logger.i("[LokalPaymentSDK] opening checkout")
    CoreModule-->>JS: log event
```

What Payment's lines look like at the listener:

- Every message starts with the SDK's nickname: `[LokalPaymentSDK] …`. Another Lokal SDK's lines carry its own prefix, so one listener tells them apart.
- Non-fatals carry three extras next to the gateway's own: `sdk`, `sdkNickname` and `sdkModule`, so a crash service can group them by SDK and module.
- Error objects carry `type`, `message`, `description` and `stack`.

Without a logger set, Payment logs nothing and does no logging work. `LokalCore.setLogger(null)` stops logging for every Lokal SDK. The logger's lifecycle, `forceLog`, threading and the reload behaviour are documented in Core's README; nothing in this package changes them.

## 7. Error surfaces

Errors are intentionally split by phase:

| Phase | Example | Surface |
|---|---|---|
| Plugin input | `gateways` is not an array | Expo prebuild failure |
| Plugin order | Core not listed before Payment in `app.json` | Expo prebuild failure from `withLokalSdk` |
| KMP build configuration | unknown gateway code | Gradle configuration failure, naming the known codes |
| Dependency integration | vendor artifact/repository unavailable | Gradle or Xcode build failure |
| Runtime input | invalid payment order | rejected `pay()` Promise, code `invalid_payment_order` |
| Runtime input | an order `JSON.stringify` cannot serialise | synchronous throw from `pay()` |
| Optional gateway absent | calling `juspayConfigure` without Juspay | rejected Promise, code `gateway_not_included` |
| Gateway not usable | order for a gateway not compiled in, or Juspay before `juspayConfigure` | `failure` event (`unsupported_gateway`, `juspay_not_initialized`) |
| Payment outcome | gateway success/failure/cancel/pending | `onPaymentEvent` |
| Bridge evolution | unknown iOS event subtype | `bridge_contract_error` event |

Do not infer a completed payment from the `pay()` Promise resolving. It only confirms that the SDK accepted the operation and assigned an ID; the outcome belongs to the event stream.

## 8. Threading

Payment UI entry points and Juspay configuration run on the main platform queue where required. Flow/async-sequence observation is lifecycle-bound. JavaScript listeners should still avoid expensive synchronous work because Expo delivers events through the application bridge.
