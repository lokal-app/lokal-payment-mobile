# @lokal-dev/react-native-payment

Payments for Expo (React Native) apps on Android and iOS: Razorpay, UPI intent, Juspay, web checkout and in-app purchase behind one call.

Your backend creates an order and names the gateway for it. The app passes that order to `pay(order)`. The SDK runs the gateway's own screen and reports the outcome in one shape, whichever gateway it was: success, pending, failure or cancelled, with the body to send back to your backend.

The SDK holds no keys and makes no network calls of its own. The gateways do, with what your backend put in the order.

- [Requirements](#requirements)
- [Install](#install)
- [Set up the plugins](#set-up-the-plugins)
- [Take a payment](#take-a-payment)
- [Results](#results)
- [Which gateways can pay now](#which-gateways-can-pay-now)
- [Juspay](#juspay)
- [UPI apps on the phone](#upi-apps-on-the-phone)
- [Logs](#logs)
- [Troubleshooting](#troubleshooting)
- [More](#more)

## Requirements

| | |
|---|---|
| Expo | SDK 54 or later, with `npx expo prebuild`. The package has native code, so it doesn't run in Expo Go. |
| iOS | 15.1 or later. Devices, and the simulator on Apple Silicon Macs. |
| Android | 7.0 (API 24) or later |
| Lokal Core | `@lokal-dev/react-native-core`, installed beside this package |

## Install

```sh
npm install @lokal-dev/react-native-core @lokal-dev/react-native-payment
```

Until 1.0.0 is out, the newest release candidates are under npm's `next` tag, and their API may still change:

```sh
npm install --save-exact @lokal-dev/react-native-core@next @lokal-dev/react-native-payment@next
```

Each version of Payment is built on one version of Core. That Core works, and so does a newer one of the same major version. With any other, the app's build stops and names the version to use.

## Set up the plugins

List both plugins in `app.json`, **Core first**, with the gateways your app uses:

```json
{
  "expo": {
    "plugins": [
      "@lokal-dev/react-native-core",
      ["@lokal-dev/react-native-payment", { "gateways": ["razorpay_checkout", "upi_intent"] }]
    ]
  }
}
```

| Gateway | Code | Android | iOS |
|---|---|---|---|
| Razorpay Checkout | `razorpay_checkout` | Yes | Yes |
| Razorpay Custom UI | `razorpay_custom_ui` | Yes | No |
| UPI intent | `upi_intent` | Yes | Yes |
| Juspay | `juspay` | Yes | Yes |
| Web checkout | `web_checkout` | Yes | Yes |
| In-app purchase | `native_iap` | No | Yes |

Only the gateways you list are built into the app. You can list one that works on a single platform: the other platform still builds, and reports it as unavailable.

| Option | What it is |
|---|---|
| `gateways` | The gateways to build in, by code. Without it the app builds, and can't take a payment. |
| `juspay.clientId` | Your Juspay client id. Needed when `gateways` has `juspay`. |
| `storeKitConfiguration` | Optional. A `.storekit` file, by its path from the app's folder, to test in-app purchases without App Store Connect. It applies only when you run the app from Xcode. |

Then build the app:

```sh
npx expo prebuild
npx expo run:android
npx expo run:ios
```

The first iOS prebuild takes several minutes, because it builds the app's Kotlin framework. Run prebuild again after you change these options or update a package.

The plugins do all the native setup. Don't add Maven repositories, pods, URL schemes or `LSApplicationQueriesSchemes` for the SDK yourself. The build downloads the SDK's libraries from `https://maven.getlokalapp.com`.

## Take a payment

**1. Listen for events once, when the app starts.** The result arrives here, not from `pay()`. An event sent while nobody listens is lost.

```ts
import { LokalPayment } from '@lokal-dev/react-native-payment';

const subscription = LokalPayment.addListener((payment) => {
  // Every result has a body for your backend. Send it as it is.
  if (payment.resultBody) sendToBackend(payment.resultBody);

  switch (payment.event.type) {
    case 'success':
      showConfirming(payment.paymentOrderId); // your backend has the last word
      break;
    case 'pending':
    case 'bridge_contract_error':
      askBackend(payment.paymentOrderId);
      break;
    case 'cancelled':
      showCancelled();
      break;
    case 'failure':
      showFailed(payment.event.message);
      break;
    default:
      break; // 'ui_presented', 'ui_dismissed', and any type a later version adds
  }
});

// subscription.remove() stops listening.
```

**2. Pay, when the user taps.** Pass your backend's order as it arrived:

```ts
async function onPayPressed() {
  const order = await createOrderOnBackend();
  try {
    const operationId = await LokalPayment.pay(order);
    // The payment has started. Its events carry this operationId.
  } catch (error) {
    // The order isn't valid (code 'invalid_payment_order'). Nothing started, and no event follows.
  }
}
```

The order is an object with these fields. Others are ignored, so you can pass your backend's whole response.

```json
{
  "payment_order_id": "order-0001",
  "gateway_checkout": "razorpay_checkout",
  "gateway_checkout_config": { "razorpay_key": "rzp_test_EXAMPLE", "data": { "order_id": "order_EXAMPLE0001", "amount": 19900, "currency": "INR" } },
  "metadata": { "source": "checkout_screen" }
}
```

| Field | What it is |
|---|---|
| `payment_order_id` | Your backend's id for the order. Every event carries it back as `paymentOrderId`. |
| `gateway_checkout` | The gateway's code, from the table above. |
| `gateway_checkout_config` | What that gateway needs. Its shape is the gateway's own. |
| `metadata` | Optional. Anything you want back. Every event carries it unchanged. |

Keep in mind:

- **Never build the order in the app,** or put a gateway's secret in it.
- **Disable the button until the result arrives.** The SDK doesn't refuse a second `pay()` while one is running.
- **Call `pay()` from a tap, not from an effect.** An effect can run twice and start two payments.
- **An event can arrive before `pay()` gives you its id.** Match events by `paymentOrderId`.

## Results

Each payment ends with exactly one of these:

| `event.type` | What it means | What to do |
|---|---|---|
| `success` | The gateway reported success. | Confirm it with your backend before you give the user anything. |
| `pending` | The phone doesn't know the outcome, for example after a UPI app was opened. | Ask your backend until it knows. |
| `cancelled` | The user closed the gateway's screen. `reason` is `user_dismissed` or `unknown`. | Let them try again. |
| `failure` | The payment failed. `message` says why, with a `code` when there is one. | Show it, and let them try again. |

`ui_presented` and `ui_dismissed` come when the gateway's screen opens and closes. They aren't results. `bridge_contract_error` is rare and only on iOS: the result couldn't be passed to JS. Ask your backend, as for `pending`.

**`resultBody`** is the JSON to send to your backend, the same from Android, iOS and Kotlin apps:

```json
{
  "payment_order_id": "order-0001",
  "gateway_checkout": "razorpay_checkout",
  "status": "success",
  "gateway_checkout_data": { "razorpay_payment_id": "pay_EXAMPLE0001", "razorpay_signature": "example-signature" },
  "metadata": { "source": "checkout_screen" }
}
```

**When no result arrives,** ask your backend for the order's state by `payment_order_id`. That happens when the system closed the app during the payment, or when JS reloaded and nobody was listening.

The main failure codes the SDK sets itself. Most others are the gateway's own:

| `code` | When |
|---|---|
| `unsupported_gateway` | The order's gateway isn't in the app's `gateways`. |
| `unsupported_platform` | The gateway doesn't work on this platform. |
| `bad_gateway_config` | `gateway_checkout_config` isn't what the gateway expects. |
| `juspay_not_initialized` | `juspayConfigure()` hasn't been called. |
| `initiate_failed` | The payment was waiting for Juspay to start, and the start failed or got no answer for 30 seconds. |
| `juspay_initiate_failed` | The payment was made after Juspay's last start had failed. |
| `juspay_activity_unavailable` | Android: there was no suitable screen for Juspay to open on. |
| `payment_flow_failed` | The gateway's code failed unexpectedly. |
| `gateway_flow_completed_without_result` | The gateway ended without reporting a result. |

## Which gateways can pay now

```ts
const status = await LokalPayment.gatewayStatus();
const canUseUpi = status.available.some(({ gateway }) => gateway === 'upi_intent');
// status.unavailable has the others in the build, each with a reasonCode and a reasonMessage.
```

Offer a payment option only when its gateway is in `available`. Check again when the payment screen opens, because a gateway can become ready while the app runs.

To send the report to your backend, use `gatewayStatusJson()`. It has the backend's `snake_case` keys.

## Juspay

Add `juspay` and your client id to the plugin's options:

```json
["@lokal-dev/react-native-payment", { "gateways": ["juspay"], "juspay": { "clientId": "your-client-id" } }]
```

For iOS, install the Ruby gem that Juspay's build script uses: `gem install xcodeproj`.

Then configure Juspay once, early, with the payload your backend gives for it:

```ts
await LokalPayment.juspayConfigure(initPayload);
```

Juspay starts in the background after this call, and a payment made meanwhile waits for it. If Juspay can't start, or gives no answer for 30 seconds, `gatewayStatus()` lists it as unavailable with `juspay_initiate_failed`. Call `juspayConfigure()` again to retry. That call resolves before Juspay has started, so check `gatewayStatus()` again later, such as when the payment screen opens. The call rejects with `gateway_not_included` when `juspay` isn't in `gateways`.

## UPI apps on the phone

```ts
const apps = await LokalPayment.installedUpiApps();
// [{ displayName: 'PhonePe', packageName: 'com.phonepe.app', urlScheme: null, supports: ['pay', 'mandate'] }]
```

Android finds every UPI app. iOS can't list apps, so there the SDK checks for the UPI apps it knows.

To show an app's icon in your own list, use `upiAppIcon()`:

```tsx
const uri = await LokalPayment.upiAppIcon(apps[0]); // 'file:///…/com.phonepe.app.png', or null
{uri && <Image source={{ uri }} style={{ width: 48, height: 48 }} />}
```

It takes an entry of `installedUpiApps()` or of `installedUpiAppsJson()`, and resolves with the app's launcher icon, as a PNG in your app's cache. That's Android only: iOS can't read another app's icon, so it resolves with `null` there and you show logos of your own.

To send the list to your backend, use `installedUpiAppsJson()`. An entry of it can go back unchanged in `allowed_apps`, in a UPI intent order's config, to choose which apps the user is offered.

## Logs

The SDK logs nothing until you set a logger. It's Core's, and every Lokal SDK in the app writes to it:

```ts
import { LokalCore, LokalLogger } from '@lokal-dev/react-native-core';

const logger = LokalLogger.create();
logger.onInfo(({ message }) => console.info(message)); // "[LokalPaymentSDK] …"
logger.onWarn(({ message }) => console.warn(message));
logger.onError(({ message, error }) => console.error(message, error));
LokalCore.setLogger(logger);
```

## Troubleshooting

| What you see | What to do |
|---|---|
| `its native module LokalPayment isn't in this build of the app` | Run `npx expo prebuild`, then build the app again. Expo Go can't run this package. |
| Prebuild: `add "@lokal-dev/react-native-core" before …` | List Core's plugin first in `app.json`. |
| The build says `app.json's gateways has '…'` | That code isn't a gateway. The message lists the ones there are. |
| Gradle: `Could not find com.lokalapps.…` | Check the build machine can reach `https://maven.getlokalapp.com`, and that Core isn't older than the one Payment is built on. |
| `pod install`: `Unicode Normalization not appropriate for ASCII-8BIT` | Run `export LANG=en_US.UTF-8`, then prebuild again. |
| `pay()` worked and no event came | Add the listener when the app starts, before any `pay()`. |
| A gateway is in `unavailable` | Read its `reasonCode` and `reasonMessage`. |
| In-app purchase can't find the product in a local test | Set `storeKitConfiguration`, and run the app from Xcode, not with `expo run:ios`. |

The [integration guide](https://github.com/lokal-app/lokal-payment-mobile/blob/main/react-native/docs/agent-integration-guide.md#troubleshooting) has a longer list.

## More

- [Integration guide](https://github.com/lokal-app/lokal-payment-mobile/blob/main/react-native/docs/agent-integration-guide.md): every step with its checks, also for coding agents.
- [How the package works](https://github.com/lokal-app/lokal-payment-mobile/blob/main/react-native/README.md): architecture, and working on the package itself.
- [Changelog](https://github.com/lokal-app/lokal-payment-mobile/blob/main/CHANGELOG.md). Within a major version the API only grows.
- [Issues](https://github.com/lokal-app/lokal-payment-mobile/issues)
- [The Kotlin Multiplatform SDK](https://github.com/lokal-app/lokal-payment-mobile/blob/main/kmp/sdk/README.md), for apps that aren't React Native.

Licensed under the [Apache License 2.0](https://github.com/lokal-app/lokal-payment-mobile/blob/main/LICENSE).
