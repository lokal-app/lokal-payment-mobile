#!/usr/bin/env bash
# Says whether a Gradle build took any of Payment's libraries from Lokal's Maven repository, where it meant to take
# them all from Maven Local, as the tree makes them.
#
#   scripts/payment-from-release.sh forget    before the build
#   scripts/payment-from-release.sh check     after it: fails, and lists them, when it took any
#
# A build that is given Maven Local asks it first, and Lokal's Maven repository for what isn't there. The tree's
# version is the last release's until the next release, so that repository has every module at it: a module the tree
# no longer publishes, or publishes under another name, comes from the release and the build passes. Nothing in the
# build's output says so.
#
# What Gradle downloads, it keeps under its home, in caches/modules-2: the files in files-2.1/<group>/<module>/
# <version>, and what it read from the module's .pom and .module in metadata-*/descriptors, by the same three names.
# Of a module it reads from Maven Local it keeps some artifacts in files-2.1 too (an .aar or a .klib), and never the
# .pom or the .module, which it reads in place.
#
# `forget` removes both, for Payment's groups at the tree's version, which an earlier build or a restored cache may
# have left: Gradle then downloads again what it needs, the .pom and the .module included. Left with what it had read
# from them, it would download a module's artifact alone, which looks like one read from Maven Local.
#
# `check` then takes a module for downloaded when files-2.1 has its .pom or its .module, or has anything of it while
# Maven Local doesn't have the module at all. Maven Local is asked first, so a module it has is never downloaded.
#
# .github/workflows/ci.yml runs both around the Compose demo's build, and
# react-native/lokal-payment-expo-sdk/scripts/check-expo-sdks.sh does with --require-maven-local.
set -euo pipefail

root="$(cd "$(dirname "$0")/.." && pwd)"
version="$(sed -n 's/^version=//p' "$root/kmp/sdk/gradle.properties")"
[ -n "$version" ] || { echo "$root/kmp/sdk/gradle.properties doesn't give Payment's version." >&2; exit 1; }
cache="${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2"
downloads="$cache/files-2.1"
maven_local="$HOME/.m2/repository"

# Every folder Gradle keeps for a module of Payment's at the tree's version, under the folders given: Payment's group
# and the groups under it (the gateways', the settings plugin's).
kept() {
  local under folder
  for under in "$@"; do
    for folder in "$under"/com.lokalapps.sdk.payment/*/"$version" "$under"/com.lokalapps.sdk.payment.*/*/"$version"; do
      [ ! -d "$folder" ] || echo "$folder"
    done
  done
}

# Of those in files-2.1, the ones that came from the repository, as <group>:<module>.
downloaded() {
  local folder module group name
  kept "$downloads" | while IFS= read -r folder; do
    module="${folder#"$downloads"/}"
    module="${module%/"$version"}"
    group="${module%%/*}"
    name="${module#*/}"
    if [ -n "$(find "$folder" -type f \( -name '*.pom' -o -name '*.module' \) -print | head -n 1)" ] ||
      [ ! -d "$maven_local/$(echo "$group" | tr . /)/$name/$version" ]; then
      echo "$group:$name"
    fi
  done
}

case "${1:-}" in
  forget)
    kept "$downloads" "$cache"/metadata-*/descriptors | while IFS= read -r folder; do rm -rf "$folder"; done
    ;;
  check)
    found="$(downloaded)"
    [ -n "$found" ] || exit 0
    echo "The build took these from Lokal's Maven repository, the release's and not the tree's:" >&2
    while IFS= read -r module; do echo "  $module:$version" >&2; done <<< "$found"
    echo >&2
    echo "Each is a module the tree doesn't publish to Maven Local under that name (./gradlew publishToMavenLocal," >&2
    echo "from kmp/sdk), and something still asks for it." >&2
    exit 1
    ;;
  *)
    echo "usage: scripts/payment-from-release.sh forget | check" >&2
    exit 2
    ;;
esac
