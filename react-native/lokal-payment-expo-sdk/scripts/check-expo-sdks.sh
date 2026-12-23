#!/usr/bin/env bash
# Checks the package on each Expo SDK it supports: packs it as npm would publish it, installs that with Core's
# package in a new app made from Expo's template for the SDK, and runs `expo prebuild` for Android and iOS. That
# shows the package installs beside that Expo (peerDependencies), that the two config plugins run on that Expo's
# templates, and that they leave Payment in the app's build. On iOS, prebuild also builds the app's Kotlin framework,
# Payment included, which reads the template's Xcode project; that needs a Mac. It doesn't build the app, unless
# asked to.
#
#   scripts/check-expo-sdks.sh             every SDK from the lowest supported to the test app's
#   scripts/check-expo-sdks.sh --lowest    the lowest only
#   scripts/check-expo-sdks.sh --newest    the newest only
#   scripts/check-expo-sdks.sh 54 55       these SDKs
#
#   --build                  also builds each app, for Android and, on a Mac, for the iOS simulator. That compiles
#                            the package's own Kotlin and Swift against Payment's libraries, which nothing else
#                            here does. It takes several times as long.
#   --require-maven-local    fails unless Payment's libraries are in Maven Local, and unless every one the builds
#                            used came from there (../../scripts/payment-from-release.sh). CI gives it, so that the
#                            check can't quietly become one of the last release.
#
# The lowest is the `expo` range in package.json. The test app (../expo-consumer) is on the newest. CI checks those
# two when a change merges, each in a job of its own: the lowest is where using something new breaks, and the newest
# is where Expo's template changed last.
#
# The framework is built from Payment's Kotlin libraries at the package's version: from Maven Local when this
# computer has them there (./gradlew publishToMavenLocal, from kmp/sdk), else from Lokal's Maven repository. CI
# publishes them to Maven Local first (.github/workflows/ci.yml, the sdk job), so there the check is of the
# libraries the tree makes, beside the Core it names. A version that is in neither place can't be built for iOS,
# and neither can anything on a Linux machine: in both cases iOS is left out, with a line that says so.
#
# Adapted from Lokal Core's script of the same name. Juspay is left out of the app's gateways: it needs a client id.
set -euo pipefail

package="$(cd "$(dirname "$0")/.." && pwd)"
consumer="$package/../expo-consumer"
catalog="$package/../../kmp/sdk/gradle/libs.versions.toml"
MAVEN_REPOSITORY='https://maven.getlokalapp.com'
GATEWAYS='["razorpay_checkout", "razorpay_custom_ui", "upi_intent", "web_checkout", "native_iap"]'

# The file's path goes to Node as an argument: in the script's text, a quote in a folder's name would end the string.
major() { node -p "(/\\d+/.exec(require(process.argv[1]).$2) || [])[0] || ''" "$1"; }

usage() {
  echo "usage: scripts/check-expo-sdks.sh [--build] [--require-maven-local] [--lowest | --newest | <sdk>...]" >&2
  exit 2
}

build=false
require_maven_local=false
rest=()
for argument in "$@"; do
  case "$argument" in
    --build) build=true ;;
    --require-maven-local) require_maven_local=true ;;
    *) rest+=("$argument") ;;
  esac
done
set -- ${rest[@]+"${rest[@]}"}

if [ "$#" -gt 0 ] && [[ $1 != --* ]]; then
  sdks=("$@")
  for sdk in "${sdks[@]}"; do [[ $sdk =~ ^[0-9]+$ ]] || usage; done
else
  [ "$#" -le 1 ] || usage
  lowest="$(major "$package/package.json" peerDependencies.expo)"
  newest="$(major "$consumer/package.json" dependencies.expo)"
  if [ -z "$lowest" ] || [ -z "$newest" ] || [ "$lowest" -gt "$newest" ]; then
    echo "Can't tell which Expo SDKs to check: the package's lowest is '$lowest', and the test app is on '$newest'." >&2
    exit 1
  fi
  sdks=()
  case "${1:-}" in
    '') for ((sdk = lowest; sdk <= newest; sdk++)); do sdks+=("$sdk"); done ;;
    --lowest) sdks=("$lowest") ;;
    --newest) sdks=("$newest") ;;
    *) usage ;;
  esac
fi

payment="$(node -p "require(process.argv[1]).version" "$package/package.json")"
# The Core that Payment is built on: its package is installed beside Payment's, at that version.
core="$(sed -n 's/^lokal-core-sdk = "\(.*\)"$/\1/p' "$catalog")"
[ -n "$core" ] || { echo "$catalog doesn't name the Core version Payment builds on (lokal-core-sdk)." >&2; exit 1; }

platform=all
maven_local=false
released=true
[ ! -e "$HOME/.m2/repository/com/lokalapps/sdk/payment/shared/$payment/shared-$payment.pom" ] || maven_local=true
if $require_maven_local && ! $maven_local; then
  echo "Payment $payment isn't in Maven Local, and --require-maven-local was given: the check would be of the last" >&2
  echo "release's libraries, or of none. Run ./gradlew publishToMavenLocal from kmp/sdk first." >&2
  exit 1
fi
if $maven_local; then
  echo "Payment $payment is in Maven Local: its Kotlin libraries are taken from there."
fi
if [ "$(uname)" != Darwin ]; then
  platform=android
  echo "Not a Mac: checking Android only."
elif ! $maven_local; then
  # 404 is a version that isn't published. Anything else but 200 is the network, which mustn't pass for that.
  pom="$MAVEN_REPOSITORY/com/lokalapps/sdk/payment/shared/$payment/shared-$payment.pom"
  status="$(curl --silent --max-time 30 --head --location --output /dev/null --write-out '%{http_code}' "$pom" || true)"
  case "$status" in
    200) ;;
    404)
      platform=android
      released=false
      echo "Payment $payment isn't in Lokal's Maven repository, as before its release, or in Maven Local: checking Android only."
      ;;
    *)
      echo "Couldn't ask Lokal's Maven repository for Payment $payment (HTTP $status). Run this again." >&2
      exit 1
      ;;
  esac
fi

if $build && ! $maven_local && ! $released; then
  echo "--build needs Payment $payment's Kotlin libraries, and they are in neither place." >&2
  exit 1
fi

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

# What an earlier build downloaded of this version, so that the last line's check is of these builds alone.
! $require_maven_local || "$package/../../scripts/payment-from-release.sh" forget

echo "Packing the package"
(cd "$package" && npm pack --silent --pack-destination "$work" > /dev/null)
tarball="$(ls "$work"/*.tgz)"

# The apps first, one at a time: npx puts create-expo-app in a folder they'd all write to at once.
for sdk in "${sdks[@]}"; do
  app="$work/app$sdk"
  (cd "$work" && npx --yes create-expo-app@latest "app$sdk" --template "blank-typescript@sdk-$sdk" --no-install --yes > /dev/null)

  # Both plugins, Core's first, and the two names prebuild would otherwise ask for.
  node -e '
    const fs = require("fs");
    const [app, gateways, mavenLocal] = process.argv.slice(1);
    const file = app + "/app.json";
    const config = JSON.parse(fs.readFileSync(file, "utf8"));
    config.expo.ios = { ...config.expo.ios, bundleIdentifier: "com.example.expocheck" };
    config.expo.android = { ...config.expo.android, package: "com.example.expocheck" };
    config.expo.plugins = [
      ...(config.expo.plugins || []),
      mavenLocal === "true" ? ["@lokal-dev/react-native-core", { useMavenLocal: true }] : "@lokal-dev/react-native-core",
      ["@lokal-dev/react-native-payment", { gateways: JSON.parse(gateways) }],
    ];
    fs.writeFileSync(file, JSON.stringify(config, null, 2));
  ' "$app" "$GATEWAYS" "$maven_local"
done

# Then every app's packages at the same time, which is most of the wait. With the app's own dependencies: npm fails
# here if the package's peerDependencies refuse this Expo.
echo "Installing in a new app on Expo SDK ${sdks[*]}"
installs=()
for sdk in "${sdks[@]}"; do
  (cd "$work/app$sdk" && npm install --no-audit --no-fund --silent "@lokal-dev/react-native-core@$core" "$tarball" > "$work/install$sdk.log" 2>&1) &
  installs+=("$!")
done
failed=false
for i in "${!sdks[@]}"; do
  if ! wait "${installs[$i]}"; then
    echo "Expo SDK ${sdks[$i]}: npm couldn't install the packages:" >&2
    cat "$work/install${sdks[$i]}.log" >&2
    failed=true
  fi
done
! $failed || exit 1

for sdk in "${sdks[@]}"; do
  echo
  echo "Expo SDK $sdk"
  app="$work/app$sdk"
  installed="$(major "$app/node_modules/expo/package.json" version)"
  if [ "$installed" != "$sdk" ]; then
    echo "Expo's template for SDK $sdk installed Expo $installed." >&2
    exit 1
  fi

  (cd "$app" && CI=1 npx expo prebuild --clean --no-install --platform "$platform")

  # Core's host project, and Payment in it: the gateways where each platform's half writes the app's settings, and
  # Payment's settings plugin named in the Android build.
  made=(.lokal-kmp/host/build.gradle.kts android/gradle.properties)
  [ "$platform" = android ] || made+=(.lokal-kmp/gradle.properties)
  for file in "${made[@]}"; do
    if [ ! -e "$app/$file" ]; then
      echo "Expo SDK $sdk: prebuild left no $file in the app." >&2
      exit 1
    fi
    case "$file" in *gradle.properties)
      if ! grep -q '^lokalGateways=.*upi_intent' "$app/$file"; then
        echo "Expo SDK $sdk: $file doesn't list the app's gateways." >&2
        exit 1
      fi
    esac
  done
  if ! grep -q 'com\.lokalapps\.sdk\.payment\.settings' "$app/android/settings.gradle"; then
    echo "Expo SDK $sdk: android/settings.gradle doesn't name Payment's settings plugin." >&2
    exit 1
  fi
  if [ "$platform" != android ] && ! grep -q 'LokalReactNativePayment' "$app/ios/Podfile.lock" 2> /dev/null; then
    # prebuild is run with --no-install, so there is a lock file only where the template ships one.
    [ ! -e "$app/ios/Podfile.lock" ] || { echo "Expo SDK $sdk: the pod LokalReactNativePayment isn't in ios/Podfile.lock." >&2; exit 1; }
  fi
  echo "Expo SDK $sdk: installed and prebuilt ($platform)"

  $build || continue
  # The app itself, which is where the package's own Kotlin and Swift are compiled, against Payment's libraries: a
  # prebuild never compiles them. One Android ABI, and the simulator only: it's the compile that is checked.
  echo "Expo SDK $sdk: building the Android app"
  if ! (cd "$app/android" && ./gradlew --console=plain --quiet :app:assembleDebug -PreactNativeArchitectures=arm64-v8a > "$work/android$sdk.log" 2>&1); then
    echo "Expo SDK $sdk: the Android app didn't build:" >&2
    tail -n 80 "$work/android$sdk.log" >&2
    exit 1
  fi
  if [ "$platform" != android ]; then
    echo "Expo SDK $sdk: building the iOS app for the simulator"
    # CocoaPods needs a UTF-8 locale, which a shell started without one doesn't have.
    if ! (cd "$app/ios" && LANG=en_US.UTF-8 LC_ALL=en_US.UTF-8 pod install > "$work/pods$sdk.log" 2>&1); then
      echo "Expo SDK $sdk: pod install failed:" >&2
      tail -n 80 "$work/pods$sdk.log" >&2
      exit 1
    fi
    workspace="$(ls -d "$app"/ios/*.xcworkspace)"
    if ! xcodebuild -workspace "$workspace" -scheme "$(basename "$workspace" .xcworkspace)" -configuration Debug \
      -sdk iphonesimulator -destination 'generic/platform=iOS Simulator' -derivedDataPath "$work/derived$sdk" \
      ARCHS=arm64 ONLY_ACTIVE_ARCH=NO CODE_SIGNING_ALLOWED=NO build > "$work/ios$sdk.log" 2>&1; then
      echo "Expo SDK $sdk: the iOS app didn't build:" >&2
      # An error's reason is often on the lines after it (which package didn't resolve, and why), so those are
      # shown too. The log's end follows, for an error xcodebuild words another way.
      grep -E -A 12 "error:|\*\* BUILD FAILED" "$work/ios$sdk.log" | head -n 150 >&2 || true
      echo "The end of xcodebuild's output:" >&2
      tail -n 40 "$work/ios$sdk.log" >&2
      exit 1
    fi
  fi
  echo "Expo SDK $sdk: built ($platform)"
done

# With Maven Local first, a module that isn't there comes from Lokal's Maven repository at the same version, and
# nothing above would say so.
! $require_maven_local || "$package/../../scripts/payment-from-release.sh" check
