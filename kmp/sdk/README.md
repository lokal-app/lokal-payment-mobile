# The Payment SDK

The Kotlin Multiplatform SDK, for Android and iOS. Its entry point is `LokalPaymentSdk`, in the package `com.lokalapps.sdk.payment`.

To use it in an app, read [`docs/integrating-the-sdk.md`](docs/integrating-the-sdk.md). This page is for working on the SDK itself.

## What's here

| Folder | What it is |
|---|---|
| `shared/` | The part every gateway shares: `LokalPaymentSdk`, the order, the result and event types, UPI app lookup. Published as `com.lokalapps.sdk.payment:shared`. |
| `gateways/` | One module per gateway: `razorpay-checkout`, `razorpay-customui`, `upi-intent`, `juspay`, `web-checkout`, `native-iap`. An app includes the ones it uses. A gateway that needs something added to the app's build has a `host-contributor` module beside it. |
| `webview/` | The web view and its JS bridge that the web checkout gateway runs in. For Payment's own modules only. |
| `gradle-plugins/` | Payment's settings plugin, `com.lokalapps.sdk.payment.settings`, and the interfaces a gateway's `host-contributor` implements. |
| `test-kit/` | Helpers for the modules' tests. Not published for apps. |
| `buildSrc/` | Build logic the modules share. |
| `docs/` | The guides: integrating the SDK, the host checklist and glue code, and adding a gateway. |

The modules are plain Kotlin Multiplatform. None of them depends on Compose, so an app with any UI can use them.

## Build and test

From this folder. It needs JDK 17 or newer, Android SDK 36 and, for the iOS targets, a Mac with Xcode.

```sh
./gradlew allTests checkKotlinAbi
```

`allTests` runs every module's tests: common, on the Android host, and on the iOS simulator. `checkKotlinAbi` checks the public API against the `api/` files, below.

A gateway whose vendor SDK can't be linked into a test program on iOS (`juspay`, `native-iap`, `razorpay-checkout`) runs its tests on the Android host only.

## The public API

Each module keeps its public API in two files, one per platform: `api/<module>.klib.api` and `api/android/<module>.api`. `checkKotlinAbi` fails when the code and the files differ. After a change you mean, rewrite them and commit the result:

```sh
./gradlew updateKotlinAbi
```

Run it by itself, not in one command with `build` or `check`.

API that only Payment's own modules use is marked `@PaymentModuleApi`: the gateway contract, and all of `webview`. An app that touches it doesn't compile, and it can change in any release. [`docs/adding-a-new-gateway.md`](docs/adding-a-new-gateway.md) says how a gateway uses it.

## Try a change in an app

The demo, [`kmp/compose-consumer/`](../compose-consumer/README.md), and the React Native test app take the SDK from Maven by version, not from these sources. Publish your build to Maven Local, where both look first for Lokal's groups:

```sh
./gradlew publishToMavenLocal
```

A copy in Maven Local wins over the same version in Lokal's Maven repository, so remove it (`~/.m2/repository/com/lokalapps/sdk/payment`) when you're done.
