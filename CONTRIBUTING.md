# Contributing

Payment runs real payments in the apps that use it, so a change here is checked carefully before it merges. Bug reports and fixes are welcome. For a new gateway, a new feature or a change to the public API, please open an issue first, so we can agree on the shape before you write it.

## Build and test

You need JDK 17 or newer, Android SDK 36, Xcode and Node. The [README](README.md#build-locally) has the commands. In short:

```sh
cd kmp/sdk
./gradlew allTests checkKotlinAbi
```

```sh
cd react-native
npm install
npm --workspace @lokal-dev/react-native-payment test
```

`allTests` runs every module's common, Android and iOS simulator tests. Without a Mac, the iOS tests and the iOS half of the API check can't run (use `checkAndroidAbi` for the Android half); CI runs all of it when a pull request is merged.

CI also builds the Compose demo, to show that an app can build on what the change publishes. To do the same, publish to Maven Local and build the demo as its [README](kmp/compose-consumer/README.md) says.

## The public API

Payment's public API is written to the `api/` folders, and the checks fail when the code and those files disagree. Apps are built on one release and move to a later one without changing their code, so within a major version the API only grows: a line may be added, never removed or changed.

After a deliberate change to the API, update the files and commit them with the change:

```sh
cd kmp/sdk && ./gradlew updateKotlinAbi
```

```sh
cd react-native && npm --workspace @lokal-dev/react-native-payment run api:update
```

Run `updateKotlinAbi` by itself, not in one command with `build` or `check`.

Read the diff. An added line is fine. A removed or changed line can only go into the next major version.

The React Native package's file writes out what each type holds, since an app reads those fields when it runs: a `field` line for each field of an object, and a `variant` line for each alternative of a union. So a renamed field is a removed line. One thing the lines can't say is which way a type goes: a new required field on a type the app fills in, such as `PaymentOrder` or the config plugin's options, is an added line that breaks that app. Make such a field optional.

CI holds a change to that. It compares the files with those of the last final release, and stops a change that removed or changed a line, with what to do about it. Until 1.0.0 is released there's no final release to compare with, and the API may still change: a release candidate is there to show what's wrong.

### What only Payment's own modules use

Payment is several modules, and what a gateway module needs from `shared` has to be public for that. It carries a marker, `@PaymentModuleApi`, and isn't part of the public API: it can change in any release, and an app that uses it gets a compile error. That covers the gateway contract (`PaymentGatewayHandler`, `LokalPaymentSdk.register`, `GatewayReadiness` and the rest) and everything in the `webview` module. It's safe because Payment's modules are always used together at one version.

Mark something only when no app needs it. Marking what a release already had in its `api/` files removes those lines, which is a break like any other.

### Data classes don't gain fields

A new field changes a data class's constructor, `copy` and `componentN`, so it's a changed line, not an added one. Ten of the types an app receives are data classes: `LokalPaymentEvent`, the four results (`PaymentResult.Success`, `Pending`, `Failure`, `Cancelled`), `GatewayStatusReport`, `AvailableGateway`, `UnavailableGateway`, `GatewayMetadata` and `UpiApp`. Within a major version none gains a field. A parameter with a default value is no way round it: it changes the compiled constructor too.

Where a type has an open map for more (`gatewayData` on a result, `extras` on `GatewayMetadata`), new information goes there. Otherwise add a new type or a new function beside the old one.

### Some lists grow

Within a major version Payment only adds API, and that includes new entries in its closed lists: a new `PaymentGateway`, `CancelReason` or `UpiAction`, a new kind of `PaymentGatewayEvent`. An app built on an older release then meets a value it has never heard of. So an app's `when` over one of them needs an `else` branch that does something safe, and the docs say so. In the React Native package the same holds for the unions (`PaymentGatewayEvent`, `CancelReason`, `UpiAction`, a result's `status`).

Adding an entry is a minor release. Removing or renaming one is a break.

### Names in build files

An app's build files name parts of Payment as text, and nothing checks those names against an `api/` file: the settings plugin's id (`com.lokalapps.sdk.payment.settings`), the `payment { }` block and its `gateways` list, the `LokalGateway` names, the `juspayClientId` Gradle property, and the React Native config plugin's options. They are part of what apps depend on. Renaming one is a break.

### Replacing something

Keep the old thing working, marked as deprecated, and add the new one beside it: `@Deprecated` in Kotlin, a `/** @deprecated */` comment in the React Native package's `index.d.ts`. Nothing was removed, so the change goes into the next minor version.

### Breaking the API on purpose

Before the first final release, 1.0.0, there's nothing to do: the API may change, and CI refuses a placeholder, which would only get in the way of releasing 1.0.0.

After it, that's a maintainer's decision. The change says so by setting Payment's version to the next major's placeholder, in the same pull request. With `main` at any 1.x version, that's:

```sh
scripts/set-version.sh 2.0.0-dev
```

Once 2.0.0 is out it's `3.0.0-dev`, and so on: CI's message has the one that applies. Between a placeholder and that major's final release (at `2.0.0-rc.1`, say) it's as before 1.0.0: the API may change, and CI refuses a placeholder. A `-dev` version only means "the next release is a major one, and the API may break". It's never released: the release sets a real version of that major over it.

### What Payment runs on

What an app has to have to use Payment is part of what it depends on, like the API.

- **Expo.** The React Native package supports Expo SDK 54 and later, for the whole of a major version. The number is the `expo` range in the package's `peerDependencies`, and a test holds it to Core's. Raising it would stop an app on the earlier Expo from installing the package, so it can only go into the next major version, set with the placeholder like any break. The same check that holds the API holds this (`scripts/check-api-since-release.sh`). Lowering it breaks nobody.
- **iOS.** Payment runs on what Core runs on, iOS 15.1 and later. The package's pod reads the number from Core's package, and no gateway may need more.
- **Android.** `minSdk` is 24 (`android-minSdk` in `kmp/sdk/gradle/libs.versions.toml`). No check holds it, so hold it by hand: raising it is a break too.
- **Lokal Core.** Payment is built on one version of Core (`lokal-core-sdk` in the same file), and an app pairs it with that Core or a newer one of the same major version. The two version numbers are otherwise independent. Core's plugin stops an app's build when Payment was built on a newer Core than the app's, or on another major version of it, so the release that moves Payment to Core's next major version makes every app move too: that release is a major release of Payment.

### The version

The version is the `version=` line of `kmp/sdk/gradle.properties`, and the React Native package, the test app and the demo carry the same number. `scripts/set-version.sh` writes them all.

Outside a release, the placeholder is the only way the version changes. A release sets the version, always to a later one, in a pull request that changes nothing else, which `scripts/release-payment.sh` opens. What it may be follows from what merged since the last final release:

| Since the last final release | The next release is | After 1.0.0 |
|---|---|---|
| The API is as it was | a patch | 1.0.1 |
| The API gained something | a minor | 1.1.0 |
| The API lost or changed something | a major | 2.0.0 |

## Rules for the SDK's modules

- **No Compose.** No module under `kmp/sdk/` depends on Jetpack Compose or Compose Multiplatform, directly or through another library. An app with any UI can then use Payment: one that isn't written in Compose shouldn't have to take Compose in to call `pay()`. The demo is a separate build so that it can use Compose freely.
- **Nothing for the app to switch on.** The SDK works out what it needs at build time from the gateways the app lists. Don't add a Gradle property or flag an app must set for Payment to build right. The exception is a value only the app can know, such as its Juspay client id.
- **Depend on a vendor's SDK, never copy it.** A gateway names its vendor's SDK as a dependency at one version. No vendor code, binary or asset is committed here.
- **No real data.** Test fixtures and sample orders use made-up values: no real order, key, client id, phone number or name.
- **A payment always ends.** Whatever a gateway's SDK does, the app gets exactly one final result for each payment it started.

## Adding a gateway

[`kmp/sdk/docs/adding-a-new-gateway.md`](kmp/sdk/docs/adding-a-new-gateway.md) is the guide: the contract a gateway implements, the module's layout on each platform, what the React Native package and the demo need, and the tests.

## Pull requests

- Branch from `main`, and keep a pull request to one change.
- Add or update tests for what you change.
- CI must pass: the Kotlin and React Native checks run when a maintainer sends the pull request to the merge queue, on `main` with the change applied. It's merged only if they pass, so run the checks above yourself first. CI runs only the checks a change can affect, by the paths it touches: a change to the docs runs none of the long ones, and one to the React Native package doesn't run the SDK's tests. [`scripts/ci-changes.sh`](scripts/ci-changes.sh) has the rules, and runs everything for a path it doesn't know.
- Add a line to [CHANGELOG.md](CHANGELOG.md) under **Unreleased** when the change is one a user of Payment would notice. A final release puts its heading below **Unreleased**, so those lines become its own.

## Licence

Payment is under the [Apache License 2.0](LICENSE). By contributing, you agree your contribution is under the same licence.
