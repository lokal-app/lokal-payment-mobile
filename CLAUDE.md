# Lokal Payment mobile

Payments for Lokal's apps (Kotlin Multiplatform, Android and iOS), and Payment's React Native package. Built on Lokal Core.

- `kmp/sdk/`: the SDK, its own Gradle build. `shared/` (the API apps use and the gateway contract), `gateways/` (one module per gateway, some with a `host-contributor`), `webview/`, `gradle-plugins/` (the settings plugin and the contributor interfaces), `test-kit/`, `docs/`.
- `kmp/compose-consumer/`: the Compose Multiplatform demo, a separate Gradle build beside the SDK's, never a module of it. It takes the SDK from Maven by version.
- `react-native/`: the React Native (Expo) package, `@lokal-dev/react-native-payment` (`lokal-payment-expo-sdk/`), and its test app (`expo-consumer/`). They take the SDK from Maven by version too.

## Checks

From `kmp/sdk/`:

```bash
./gradlew allTests checkKotlinAbi
```

`allTests` runs every module's common, Android host and iOS simulator tests; the multiplatform modules have no `test` task. The iOS simulator tests need Xcode. `updateKotlinAbi` rewrites the `api/` files, and can't share a Gradle command with `build` or `check`.

From `react-native/`:

```bash
npm --workspace @lokal-dev/react-native-payment test
```

That builds the config plugin, checks the JS API file (`lokal-payment-expo-sdk/api/react-native-payment.api`, rewritten with `npm --workspace @lokal-dev/react-native-payment run api:update`) and runs the Node tests.

The demo and the test app need the SDK's version in Maven Local first: `./gradlew publishToMavenLocal` from `kmp/sdk/`. The demo's README has its build commands.

## Rules

`CONTRIBUTING.md` has them. The ones that are easy to break:

- No Compose in any module under `kmp/sdk/`.
- No Gradle property or flag an app must set, except a value only the app knows (the Juspay client id).
- The public API only grows within a major version. Data classes an app receives never gain a field. What `@PaymentModuleApi` marks is for Payment's own modules and may change.
- Test fixtures and sample orders hold made-up values only.
- The version changes only by a release, or to the next major's `-dev` placeholder in a change that means to break the API.

## Release

Payment and its React Native package share one version, and are released together, by one command from the repository root, on `main` with a clean git tree:

```bash
scripts/release-payment.sh <version>
```

It checks that the Core version Payment builds on (`lokal-core-sdk` in `kmp/sdk/gradle/libs.versions.toml`) is in Lokal's Maven repository, and final when `<version>` is final. It checks Payment's public API against the last final release (`scripts/check-api-since-release.sh`): a removed or changed line in the `api/` files, Kotlin's under `kmp/sdk/` or the React Native package's JS, needs a version of the next major, and an added line needs at least the next minor. A pre-release such as `1.0.0-rc.1` isn't compared with, so the API may change until `1.0.0`. A `-dev` version can't be released: `X.0.0-dev` is the placeholder a pull request that means to break the API sets, which is the only way the version changes outside a release (`scripts/check-version-change.sh`). CI runs both checks on every merge; `CONTRIBUTING.md` has the rules.

It then sets the version (`scripts/set-version.sh`: the Gradle `version`, the package's `version` and `lokalPaymentSdk.nativeVersion`, the test app's pin and the demo's two; a final version also gets its heading in `CHANGELOG.md`, below **Unreleased**), runs the checks above, and opens a pull request for the version (`release/payment-v<version>`) that it puts in `main`'s merge queue. Once that merges, it tags the merged commit `payment-v<version>` and pushes the tag. The tag starts `.github/workflows/publish-payment.yml`, which builds the release as a Maven repository of that one version (`./gradlew releaseArchive`, from `kmp/sdk/`), signs it with the repository's secrets and attaches it to a release on GitHub. The script waits for that, then starts the "Add a release" workflow of Lokal's Maven repository ([lokal-app/maven](https://github.com/lokal-app/maven), served at `https://maven.getlokalapp.com`), which checks every file's signature before publishing, and waits until Payment can be downloaded. The workflow's last job waits for the same thing and then publishes `@lokal-dev/react-native-payment` to npm, from GitHub and with no stored token. Run by hand, `publish-payment.yml` builds the archive and keeps it with the run, and tests the package; it publishes nothing.

`--dry-run` stops before anything is committed, tagged or pushed. Run again after it stopped part-way, the script goes on from where the release is. `--npm-by-hand` is for the package's first version only, which npm can't take from the workflow: the script then ends by printing the two commands that publish the tarball the workflow packed. Never reuse a version: a published version is never changed or removed, and the Maven repository refuses one it already has.
