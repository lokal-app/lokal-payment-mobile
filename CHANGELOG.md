# Changelog

What changed in each release of Payment and its React Native package, `@lokal-dev/react-native-payment`. The two share one version.

Versions follow [Semantic Versioning](https://semver.org). Within a major version Payment's public API only grows.

## Unreleased

1.0.0 is the first public release, in Lokal's Maven repository (`https://maven.getlokalapp.com`) under the group `com.lokalapps.sdk.payment`, and on npm as `@lokal-dev/react-native-payment`.

- One call, `pay(order)`, for the order the backend created. It runs the gateway the order names and reports one result shape: success, pending, failure or cancelled, with the body to send to the backend.
- `pay` throws when the order isn't valid. In Kotlin a call to it compiles only in a function that opts in with `@OptIn(ThrowsInvalidPaymentOrder::class)`, as the reminder to catch that.
- Gateways, each a module an app includes or leaves out: Razorpay Checkout, Razorpay Custom UI, UPI intent, Juspay, web checkout, and in-app purchase on iOS.
- `gatewayStatus()` says which gateways the app's build has and which it can't use, with the reason. `installedUpiApps()` lists the UPI apps on the device.
- What goes to the backend has the same keys from Kotlin and from React Native: a result's `resultBody`, the status report (`toJson()` in Kotlin, `LokalPayment.gatewayStatusJson()` in the React Native package) and the UPI apps (`toJsonArray()` in Kotlin, `LokalPayment.installedUpiAppsJson()` in the package). Kotlin makes all three, for the package too.
- A Juspay that can't start with its init payload is reported: `gatewayStatus()` lists it as unavailable with `juspay_initiate_failed`, and a payment fails at once with that code. Juspay giving no answer for 30 seconds counts as that, so a payment no longer waits on it.
- On iOS, Juspay's page goes up over the screen that is on top when the payment starts, and is taken down before the result is reported, so an app can show its own result screen at once.
- Juspay's HyperSDK is 2.2.10 on iOS and 2.2.9 on Android. They were 2.2.8 and 2.2.8-rc.01.
- For Kotlin Multiplatform apps on Android and iOS, and for Expo apps through the React Native package.
- Built on Lokal Core 1.0: Payment logs through Core's logger and reads the current screen from it, so an app sets those up once for every Lokal SDK.

### Moving from a `0.1.0-alpha` version

The `0.1.0-alpha` versions had other names and were not public. An app on one changes these:

- **The React Native package** is `@lokal-dev/react-native-payment`, on npm: `npm install` needs no token or `.npmrc`. It was `@lokal-app/react-native-payment` on GitHub Packages. Change the name in `package.json`, in imports and in `app.json`'s plugins, and remove the `.npmrc` lines for the `@lokal-app` scope if nothing else uses them. Core's package changes the same way, to `@lokal-dev/react-native-core`.
- **The Maven group** is `com.lokalapps.sdk.payment`, and the Kotlin packages start with the same. They were `com.getlokalapp.paymentsdk`. The gateway groups follow: `.juspay`, `.razorpay`, `.nativeiap`.
- **The Gradle settings plugin** is `com.lokalapps.sdk.payment.settings`. It was `com.getlokalapp.paymentsdk.lokal-payment`.
- **Payment's Kotlin libraries come from Lokal's Maven repository,** by version. The React Native package no longer carries them in a `maven/` folder; Core's config plugin adds the repository to the app's build. A Kotlin Multiplatform app adds `https://maven.getlokalapp.com` to its plugin and library repositories.
- **Payment builds on Core 1.0.** Core's own changelog lists what changed there, such as settings saved by an alpha version not being carried over.
- **iOS 15.1 and Expo SDK 54 are the lowest supported,** as for Core. The package's pod asked for iOS 16.0.
- **There is no `iosX64` target,** so the iOS simulator needs an Apple Silicon Mac.
- **Juspay needs the app's own client id** (`juspayClientId`, or `juspay.clientId` in the React Native plugin's options). An app that lists Juspay among its gateways gives one, and the build stops if it's missing. An app that doesn't list Juspay needs none.
- **`LokalPayment.addListener` takes the callback alone,** in the React Native package: `addListener(listener)`. It took the event's name first.
- **A UPI app's label is `display_name`** in an entry of the UPI intent gateway's `allowed_apps`, as it is in what `installedUpiApps()` gives. It was `name`. The chooser shows that label when the backend sends one.
- **A gateway's name is `gateway_checkout`** in an entry of the status report's JSON (`toJson()`), under `available` and `unavailable`, as it is in the payment order and in a result's `resultBody`. It was `gateway`.
- **An invalid order is rejected with the code `invalid_payment_order`** on iOS too, as on Android.
- **Every payment ends with a result.** A gateway that goes silent times out, and Juspay's teardown is reported.
- **What only Payment's own gateway modules use isn't public API any more,** and can change in any release: what `@PaymentModuleApi` marks (`PaymentGatewayHandler`, `LokalPaymentSdk.register`, `GatewayReadiness`, `GatewayCapability`, `lenientJson`, and the `webview` module's sessions, requests and JS bridge). An app that used any of it no longer compiles.

Also new since the alphas:

- `LokalPayment.installedUpiAppsJson()` in the React Native package gives the installed UPI apps with the backend's keys, as `List<UpiApp>.toJsonArray()` does in Kotlin.
- A UPI app's launcher icon, for an app that draws its own list: `UpiApp.loadIconPng()` (PNG bytes) and `UpiApp.iconFileUri()` (a PNG file's `file://` URI) in Kotlin, with `UpiApp.loadIcon()` (a `Drawable`) for Android code, and `LokalPayment.upiAppIcon(app)` in the React Native package, which gives the file's URI. Android has the icon. iOS can't read another app's, so each gives `null` there.
- An app that uses Payment's Kotlin API gets `kotlinx.serialization` and `kotlinx.coroutines` with it, since their types are in that API.
- A React Native app built without the package's native module says so when it starts.
