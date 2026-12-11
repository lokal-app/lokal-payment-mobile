#!/usr/bin/env bash
# Says which of CI's checks a change needs, from the paths it changes, one to a line on stdin.
#
#   git diff --name-only <base> HEAD | scripts/ci-changes.sh
#
# Prints two lines for $GITHUB_OUTPUT: kmp=true|false (the SDK's tests and the Compose demo) and
# react-native=true|false (the package's tests and its Expo checks). .github/workflows/ci.yml runs it first, and skips
# what a change can't affect. When a path isn't one it knows, it says both: a check run for nothing costs minutes, one
# skipped for a change it should have seen lets that change through.
#
# - Docs (any .md, kmp/sdk/docs/, react-native/docs/, LICENSE): neither.
# - kmp/sdk/: both. The React Native package's Kotlin is built on the SDK, and its Expo checks build that.
# - Anywhere else under kmp/ (the demo): kmp only.
# - react-native/: react-native only.
# - The workflows, scripts/, and the files that hold a version or a dependency's (gradle.properties, package.json,
#   package-lock.json, libs.versions.toml): both. Each side reads them.
# - The package's test-fixtures/: both. The SDK's tests and the package's tests each check against them.
# - No paths at all: both, since that isn't a change this was written for.
set -euo pipefail

kmp=false
react_native=false
seen=false
both() { kmp=true; react_native=true; }

while IFS= read -r path; do
    [ -n "$path" ] || continue
    seen=true
    case "$path" in
        .github/*|scripts/*|*gradle.properties|*package.json|*package-lock.json|*libs.versions.toml) both ;;
        react-native/lokal-payment-expo-sdk/test-fixtures/*) both ;;
        *.md|kmp/sdk/docs/*|react-native/docs/*|LICENSE) ;;
        kmp/sdk/*) both ;;
        kmp/*) kmp=true ;;
        react-native/*) react_native=true ;;
        *) both ;;
    esac
done

[ "$seen" = true ] || both
echo "kmp=$kmp"
echo "react-native=$react_native"
