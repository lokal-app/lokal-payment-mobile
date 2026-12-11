# Optional KMP bridge APIs

This directory contains small native-bridge adapters for APIs whose KMP artifact is optional.
They are not another SDK layer and must not contain React Native model mapping or payment logic.

Each optional API has two source variants:

- `available`: compiled when the corresponding gateway artifact is selected; it delegates to that
  artifact's public KMP API.
- `unavailable`: compiled when the artifact is absent; it keeps the bridge symbol stable and throws
  a controlled `gateway_not_included` error.

`kmp/lokal-sdk.gradle.kts` selects exactly one variant as a `commonMain` source directory of the
app's Kotlin project (Core's host), so the bridge compiles into the same framework and AAR as the
selected Payment modules. This keeps the conditional compilation visible without generating Kotlin
source from Gradle strings. A new optional gateway adds a folder here with both variants and one
line in `kmp/lokal-sdk.gradle.kts`.
