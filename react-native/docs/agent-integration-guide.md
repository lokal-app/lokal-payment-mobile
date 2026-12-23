# Integrating the Lokal Payment RN SDK: guide for coding agents

Follow this guide to add `@lokal-dev/react-native-payment` to an Expo / React Native app. Do the steps in order, and check each one before moving on. When something here disagrees with your assumptions about the SDK, this guide and [`index.d.ts`](../lokal-payment-expo-sdk/index.d.ts) win.

The package builds on `@lokal-dev/react-native-core`, which holds the app's one Kotlin project (every Lokal SDK the app uses is compiled into it) and the logger every Lokal SDK writes to. Both packages are installed from the public npm registry and configured; Core's README (`node_modules/@lokal-dev/react-native-core/README.md` once installed) documents the logger and the host build.

## Rules

- **Expo prebuild only.** The SDK is an Expo module with a config plugin. The app must use Continuous Native Generation (`npx expo prebuild`, `npx expo run:*`). Do not hand-edit `android/` or `ios/` to add the SDK; prebuild regenerates them.
- **Core first.** `@lokal-dev/react-native-core` goes before `@lokal-dev/react-native-payment` in `app.json`'s plugins. Prebuild fails otherwise.
- **Registry packages only.** Install both packages from the public npm registry by version. Don't publish the native SDKs to Maven Local, check out SDK sources, or install from `file:` paths or tarballs.
- **No native wiring by hand.** Never add Maven repositories, AARs, `*-android` artifacts, Swift packages, XCFrameworks, URL schemes or `LSApplicationQueriesSchemes` for the SDK or its gateways. The config plugins and the native Lokal Gradle plugins do all of it.
- **Payment data comes from the backend.** `pay()` takes the merchant backend's create-order response as it arrived. Never build it in the app, and never put secrets or test keys in app code.
- **One listener, before paying.** Add the payment event listener before calling `pay()`, and keep it for the app's lifetime. `pay()` only returns an operation ID; the outcome always arrives as an event.
- **Check readiness first.** Only call `pay()` for a gateway that `gatewayStatus()` lists under `available`.
- **Don't commit generated state:** `android/`, `ios/` (when the app uses prebuild), `.expo/` and `.lokal-kmp/`. The last one ignores itself; you don't need to add it to `.gitignore`.

## Requirements

| Item | Requirement |
|---|---|
| Expo / React Native | Expo SDK 54 or later. Tested with Expo 57 and React Native 0.86; the package also builds in apps on Expo 54 and 55. |
| iOS | iOS 15.1+, Xcode, CocoaPods. Simulator builds are arm64 only. CocoaPods on Ruby 3.4 needs a UTF-8 locale (`export LANG=en_US.UTF-8`). |
| Android | JDK 17 or 21, Android SDK |
| Native SDKs | Nothing to install. The builds download Lokal's Kotlin libraries and Gradle plugins from `https://maven.getlokalapp.com`, so the build machine must reach it. |
| Juspay on iOS only | The `xcodeproj` Ruby gem (`gem install xcodeproj`), so HyperSDK can add its URL schemes to `Info.plist`. |

## Gateways

Use these codes in `app.json`; the backend sends one as the order's `gateway_checkout`. The native SDK is the source of truth; the RN package has no copy of this list.

| Code | Android | iOS |
|---|---|---|
| `razorpay_checkout` | Yes | Yes |
| `razorpay_custom_ui` | Yes | Reported unavailable |
| `upi_intent` | Yes | Yes |
| `juspay` | Yes | Yes |
| `web_checkout` | Yes | Yes |
| `native_iap` | Reported unavailable | Yes |

"Reported unavailable" means the build succeeds, and `gatewayStatus()` lists the gateway under `unavailable` with a reason.

## Step 1: Check npm can see the packages

Both packages are on the public npm registry. The app needs no `.npmrc` entry and no token for them. If the app's `.npmrc` routes the `@lokal-dev` scope to another registry, remove that line.

**Check:** `npm view @lokal-dev/react-native-core@1.0.0-rc.8 version` prints `1.0.0-rc.8`.

## Step 2: Install both packages

```sh
npm install @lokal-dev/react-native-core@1.0.0-rc.8 @lokal-dev/react-native-payment@<version>
```

Payment's Kotlin libraries are built against one Core version, so install the Core version that matches Payment. For the source in this repo that is Core `1.0.0-rc.8`.

`<version>` is a release of `@lokal-dev/react-native-payment`. Until 1.0.0 is out the releases are candidates, and `npm view @lokal-dev/react-native-payment@next version` prints the newest. `0.1.0-alpha.5` and earlier are another package: `@lokal-app/react-native-payment` on GitHub Packages, built on the old `@lokal-app/react-native-core`. This guide has no route for installing from source.

### Versions

| Payment | Core |
|---|---|
| `1.0.0-rc.5` | `1.0.0-rc.7` (`@lokal-dev/react-native-core`, as is the row below) |
| `1.0.0-rc.1` to `1.0.0-rc.4` | `1.0.0-rc.5` |
| `0.1.0-alpha.5` (`@lokal-app/react-native-payment`, as are the rows below) | `0.1.0-alpha.4` (`@lokal-app/react-native-core`, as are the rows below) |
| `0.1.0-alpha.4` | `0.1.0-alpha.3` |
| `0.1.0-alpha.3` | `0.1.0-alpha.3` |
| `0.1.0-alpha.1` | `0.1.0-alpha.1` |

What is tested: Expo 57 with React Native 0.86. Two things matter for Expo 55 with React Native 0.83 on JDK 21. Both hold in Core `1.0.0-rc.8` and in Payment's source:

- Core's Android host plugin looks for the SDKs' modules in the Kotlin project (`:lokal-kmp`) only and configures no other project early, so a library whose build script waits for `:app`, such as `@notifee/react-native`, causes no circular evaluation.
- Neither bridge sets a Java target. A bridge pinned to Java 17 fails with "Cannot inline bytecode built with JVM target 21 into bytecode that is being built with JVM target 17" when Expo's module compiles to Java 21.

**Check:** these exist under `node_modules/`:
- `@lokal-dev/react-native-core/plugin/build/index.js`;
- `@lokal-dev/react-native-payment/plugin/build/withLokalPayment.js`.

## Step 3: Configure the plugins

Add both plugins to `app.json` (or `app.config.js`), Core first:

```json
{
  "expo": {
    "plugins": [
      "@lokal-dev/react-native-core",
      [
        "@lokal-dev/react-native-payment",
        {
          "gateways": ["razorpay_checkout", "upi_intent", "juspay"],
          "juspay": { "clientId": "<merchant client id>" }
        }
      ]
    ]
  }
}
```

Core's option that matters here (Core's README lists the others):

| Option | Required | Meaning |
|---|---|---|
| `useMavenLocal` | No | Leave it out in apps (default `false`). It adds Maven Local ahead of Lokal's Maven repository, for SDK developers testing a locally published SDK build. It covers Payment too; Payment has no option of its own. |

Core's plugin adds Lokal's Maven repository, `https://maven.getlokalapp.com`, to the app's Gradle repositories, so the app adds no repository for Lokal's libraries.

Payment's options:

| Option | Required | Meaning |
|---|---|---|
| `gateways` | No, but nothing can be paid without it | Array of gateway codes to build in. Payment's Kotlin libraries cover every gateway; only these are compiled into the app. Left out, the app builds with no gateway. |
| `juspay.clientId` | Only with `juspay` | Juspay merchant client ID, as a single-line string. The plugin rejects any other type or a value with a line break; the native Juspay setup fails the build if it's missing or blank. |
| `storeKitConfiguration` | No | Path to a `.storekit` file, relative to the app root, for testing `native_iap` purchases locally. Only applies when the app is run from Xcode. |

The plugin names must be exactly `@lokal-dev/react-native-core` and `@lokal-dev/react-native-payment`.

## Step 4: Prebuild and build

```sh
npx expo prebuild --clean
npx expo run:android
npx expo run:ios
```

Run prebuild from the app folder, never from a package folder. The iOS prebuild runs a Kotlin/Native build to create the shared framework, so the first one takes several minutes. That's expected.

**Check after prebuild:**
- `android/settings.gradle` includes `:lokal-kmp`.
- `android/gradle.properties` has `lokalGateways=<your gateways>` and `lokalCoreVersion=<the installed Core's version>`.
- `android/settings.gradle` and `.lokal-kmp/host/settings.gradle.kts` name `com.lokalapps.sdk.payment.settings`.
- `.lokal-kmp/build/XCFrameworks/current/LokalSdkKmp.xcframework` exists.

Rerun `npx expo prebuild` after changing the plugin options or upgrading a package. Reloading JavaScript is not enough for native changes.

## Step 5: Use the API

Import from the package roots:

```ts
import { LokalPayment } from '@lokal-dev/react-native-payment';
import type { LokalPaymentEvent, PaymentOrder } from '@lokal-dev/react-native-payment';
import { LokalCore, LokalLogger } from '@lokal-dev/react-native-core';
```

### Listen for events (once, at app start)

```ts
const subscription = LokalPayment.addListener((event: LokalPaymentEvent) => {
  // event.operationId matches the ID returned by pay()
  // event.resultBody: set for every terminal result. POST it to the backend's results API as is.
  if (event.resultBody) postResult(event.resultBody);
  switch (event.event.type) {
    case 'ui_presented':
    case 'ui_dismissed':
      break; // gateway UI shown or hidden
    case 'success':
      // event.event.gatewayData: the gateway's raw result, already inside resultBody as gateway_checkout_data.
      break;
    case 'pending':
      // payment not final yet; resolve it with the backend
      break;
    case 'cancelled':
      // event.event.reason: 'user_dismissed' | 'unknown'
      break;
    case 'failure':
      // event.event.code, event.event.message, event.event.gatewayData
      break;
    case 'bridge_contract_error':
      // iOS only: the native SDK sent an event type this package version doesn't map; treat as failure
      break;
  }
});
// on teardown: subscription.remove();
```

Each payment produces at most one `ui_presented` / `ui_dismissed` pair, then exactly one final event: `success`, `pending`, `cancelled` or `failure`. Treat `success` as a client-side signal only; the backend confirms the payment.

- **`ui_dismissed`** is always followed immediately by exactly one final event. Don't wait for anything between them.
- **`cancelled`**: the user dismissed the gateway's UI, including the UPI app picker. Juspay's `backpressed` and `user_aborted` arrive as `cancelled` with reason `user_dismissed`.
- **`pending`**: the outcome is unknown; ask the backend. Sources: a UPI app returning to the app on either platform (even with no response), Juspay's `authorizing` / `pending_vbv`, a payment UI destroyed mid-payment, and a gateway that reported nothing for 30 minutes.
- **`failure`**: `code` can be an empty string, for a Juspay status the SDK doesn't recognise that came without an error code. Don't rely on `code` being non-empty.
- **`resultBody`** is on every final event. Its `gateway_checkout_data` is always present on `success` and `pending`, and can be `{}` on a `pending` with no gateway payload. On iOS, an event that can't be converted arrives as `bridge_contract_error` with no `resultBody`, in place of the final event.
- **`paymentOrderId`** is the order's `payment_order_id`, unchanged, on every event.

Every `pay()` that resolved gets exactly one final event, with two exceptions: the process died, or no JS listener was subscribed when the event was sent. In both, get the order's state from the backend by `payment_order_id`.

### Check which gateways are ready

```ts
const status = await LokalPayment.gatewayStatus();
const ready = new Set(status.available.map((g) => g.gateway));
// status.unavailable[i].reasonCode / reasonMessage explain the others
```

Enable a pay button only when its gateway is in `ready`. Call `gatewayStatus()` again after anything that changes readiness, such as `juspayConfigure`.

### Pay

```ts
// The backend's create-order response, passed through untouched. The native SDK owns
// the envelope: payment_order_id, gateway_checkout, gateway_checkout_config and optional metadata
// (echoed on every event). Other fields are ignored.
const order: PaymentOrder = await createOrder(); // your backend call
const operationId = await LokalPayment.pay(order);
```

- `pay()` rejects only when the order violates the envelope, with code `invalid_payment_order` on both platforms. Nothing was started and no event follows.
- An order `JSON.stringify` can't serialise (a `BigInt`, a circular reference) makes `pay()` throw synchronously, before any Promise exists.
- Every other outcome arrives as an event, including the two that look like setup errors: a gateway that isn't in `gateways` (`failure`, code `unsupported_gateway`) and Juspay before `juspayConfigure()` (`failure`, code `juspay_not_initialized`). In both, `pay()` resolves first.
- The app owns repeat-tap prevention; the backend owns idempotency.
- Start `pay()` from a user action, not from an effect. An effect can run again on remount, and React StrictMode runs effects twice in development.

### Reloads and process death

- A payment keeps running natively through a JS reload.
- Events sent while no JS listener is subscribed are dropped; there is no replay.
- A final event sent after the new JS subscribed reaches it with the old `operationId` and `paymentOrderId`. Match by `paymentOrderId`, and don't discard events for operation IDs the current JS didn't start.
- After process death the result is lost. Recover through the backend by `payment_order_id`.

### Juspay: configure before paying

Call once, early (for example after login), with the initiate payload from the backend:

```ts
await LokalPayment.juspayConfigure(initPayload); // tenantId is optional
```

Until it has run, `gatewayStatus()` reports Juspay as unavailable and a Juspay `pay()` ends with a `failure` event, code `juspay_not_initialized`. The promise resolves before Juspay has initiated, so it doesn't say the payload worked: when Juspay can't start with it, or gives no answer for 30 seconds, `gatewayStatus()` reports Juspay as unavailable with `juspay_initiate_failed`, and a `pay()` fails with that code, until a later `juspayConfigure()` succeeds. That call resolves before its initiate has finished too, so a `gatewayStatus()` read straight after it can still say `juspay_initiate_failed`: read it again later, such as when the payment screen opens, and don't keep the earlier answer. If `juspay` isn't in `gateways`, the call rejects with code `gateway_not_included`.

- Repeat calls are safe. They update the cached payload, and don't restart HyperSDK unless its last initiate failed: then they start a new one.
- `tenantId` comes from the first call only.
- The Promise resolving doesn't mean HyperSDK is ready yet. It keeps initiating in the background, and a `pay()` made meanwhile waits for it.

### UPI apps

```ts
const apps = await LokalPayment.installedUpiApps(); // [{ displayName, packageName, urlScheme, supports }]

// To send them to your backend, ask for them with the backend's keys, which are snake_case:
const appsForBackend = await LokalPayment.installedUpiAppsJson(); // [{ display_name, package_name, url_scheme, supports }]
```

To send some of the apps, filter that array. An entry of it can go back as it is in the UPI intent gateway's `allowed_apps`. The status report has the same pair: `gatewayStatus()` for the app, `gatewayStatusJson()` for the backend.

### Logging (optional, through Core)

Payment has no logger API. Set Core's logger once; every Lokal SDK in the app writes to it:

```ts
const logger = LokalLogger.create();
const subs = [
  logger.onDebug(({ message }) => console.debug(message)),
  logger.onInfo(({ message }) => console.info(message)),
  logger.onWarn(({ message }) => console.warn(message)),
  logger.onError(({ message, error, tag }) => console.error(message, tag, error)),
  logger.onNonFatal(({ message, error, extras }) => reportNonFatal(message, error, extras)),
];
LokalCore.setLogger(logger);

// teardown
LokalCore.setLogger(null);
subs.forEach((s) => s.remove());
logger.destroy();
```

- Without `setLogger`, the SDK logs nothing and does no logging work.
- Only one logger is installed at a time, for every Lokal SDK; `setLogger` replaces the previous one and `setLogger(null)` stops them all.
- Payment's messages start with `[LokalPaymentSDK] `; its non-fatals carry `sdk`, `sdkNickname` and `sdkModule` extras next to the gateway's own.
- `error` objects have `type`, `message`, `description` and `stack`.
- The rest of the contract (`destroy()`, `forceLog`, JS reloads, `ERR_UNKNOWN_LOKAL_LOGGER`) is in Core's README.

## Step 6: Verify

1. The app launches on both platforms without a "native module not found" error.
2. `gatewayStatus()` lists every configured gateway, under `available` or with an expected reason under `unavailable`.
3. With Core's logger set, lines starting with `[LokalPaymentSDK]` appear.
4. A sandbox payment with a fresh backend order produces `ui_presented`, then a terminal event with the same `operationId` and your `metadata`.

## Troubleshooting

| Symptom | Cause and fix |
|---|---|
| Prebuild: plugin not found | The plugin names in `app.json` must be `@lokal-dev/react-native-core` and `@lokal-dev/react-native-payment`, and both packages must be installed. |
| Prebuild: `add "@lokal-dev/react-native-core" before "@lokal-dev/react-native-payment" in app.json's plugins` | Core's plugin is missing or listed after Payment's. Put it first. |
| `npm install`: 404 for `@lokal-dev/…` | That version isn't published, or an `.npmrc` routes the `@lokal-dev` scope to another registry. Both packages are on the public npm registry. |
| Prebuild: `Cannot find module …/plugin/build/…` | The package wasn't installed from the registry. Reinstall it from npm; the published package includes the compiled plugin. |
| Prebuild: `ERR_NO_MATCH` | The app's Android template differs from the Expo 57 / RN 0.86 template the plugin was tested with, so a line the plugin inserts next to is missing. Use those versions, or report the template difference. |
| Prebuild (its iOS framework build) or the Android build fails asking for `juspay.clientId` | `juspay` is in `gateways` without a client ID. Add `juspay.clientId`. |
| Prebuild: `juspay.clientId must be a string` / `must be a single line` | Pass the client ID as a plain one-line string, for example from an env var without a trailing newline. |
| Prebuild (its iOS framework build) or the Android build: `app.json's gateways has '<code>'. Known gateways: …` | A gateway code the native SDK doesn't publish. Use one from the list the error prints. |
| iOS prebuild: `pod install` fails with `Unicode Normalization not appropriate for ASCII-8BIT` | CocoaPods on Ruby 3.4 needs a UTF-8 locale. `export LANG=en_US.UTF-8`, then prebuild again. |
| Android: `project ':lokal-kmp' is missing` | Core's plugin isn't in `app.json`, or prebuild didn't run. Add it and run `npx expo prebuild`. |
| Gradle: `Could not find com.lokalapps.…` | Lokal's libraries come from `https://maven.getlokalapp.com`. Check the build machine can reach it, and that the version in the error is the one the installed package names. A missing `com.lokalapps.sdk.core` version means Core and Payment versions don't match; install matching versions, then `npx expo prebuild`. |
| iOS Swift errors in the bridge, such as `cannot find 'pay(orderJson:)'` | The Kotlin libraries don't match the package's bridge, usually because `useMavenLocal: true` picked up an older SDK build. Remove `useMavenLocal`, reinstall both packages from the registry, then `npx expo prebuild --clean`. |
| iOS: `No such module LokalSdkKmp` | The XCFramework wasn't staged. Run `npx expo prebuild --clean`, then build through the generated scheme. |
| A gateway is in `unavailable` | Read its `reasonCode`. It may not be in `gateways`, may not support this platform, or may need setup such as `juspayConfigure`. |
| `pay()` returned an ID but no event arrived | No listener was active when the event was sent: it was added after `pay()`, or JS reloaded mid-payment. Add the listener at app start, and get the order's state from the backend by `payment_order_id`. |
| Android: `Cannot inline bytecode built with JVM target 21 into bytecode that is being built with JVM target 17` | Something in the build gives Expo's modules one Java version and the Lokal modules another. Neither Lokal bridge sets a JVM target. Look for a rule in the app's Gradle files, or a config plugin, that sets a JVM target or toolchain for some modules only, and apply it to all or none. |
| `failure` right after `pay()` | Usually the gateway isn't ready, or the backend order is stale or invalid. Check `gatewayStatus()` and use a fresh order. |
| No SDK log lines | `LokalCore.setLogger` wasn't called, or the logger was destroyed. Set a logger from `@lokal-dev/react-native-core`, not from this package. |
| `native_iap` says the product isn't found | Local StoreKit testing needs `storeKitConfiguration` and a run from Xcode (`ios/<App>.xcworkspace`). `expo run:ios` doesn't apply it. |
| Juspay URL schemes missing on iOS | Install the `xcodeproj` gem, then rebuild. |

## For SDK maintainers

Apps never need this section. To test an unreleased SDK build, publish it with `./gradlew publishToMavenLocal` (Payment's from `kmp/sdk/`; Core's from its own repo) and set `useMavenLocal: true` on Core's plugin. Maven Local is read ahead of Lokal's Maven repository, so a copy there is used in place of the same version on the repository.

Inside this repo, the test app in `expo-consumer/` takes Payment as an npm workspace and Core from npm, and sets `useMavenLocal: true`. Run `npm install` at `react-native/`; `prepare` builds Payment's plugin.

Releasing is in the [README](../README.md#releasing).

## Further reading

The architecture docs in this folder explain how the pieces fit together: start with [`README.md`](./README.md). [`02-configuration-and-prebuild.md`](./02-configuration-and-prebuild.md) covers what the plugins generate, and [`07-build-phases-and-troubleshooting.md`](./07-build-phases-and-troubleshooting.md) covers build phases in depth. Core's README covers the Kotlin project, the framework build and the logger.
