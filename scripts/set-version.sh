#!/usr/bin/env bash
# Sets Payment's version everywhere it's kept: the Gradle version, the React Native package's version, the
# test app's pin, and the Compose demo's two pins. Refreshes the lock file.
#
#   scripts/set-version.sh <version>
#
# The release script runs it. Payment and its React Native package share one version, and both consumers in this
# repo are kept on it.
set -euo pipefail

PACKAGE='@lokal-dev/react-native-payment'

repo_dir="$(cd "$(dirname "$0")/.." && pwd)"
rn_dir="$repo_dir/react-native"
demo_dir="$repo_dir/kmp/compose-consumer"

version=${1:-}
[[ $version =~ ^[0-9]+\.[0-9]+\.[0-9]+(-[0-9A-Za-z.-]+)?$ ]] || { echo "usage: scripts/set-version.sh <version>" >&2; exit 2; }

# set_line <file> <the line's start, as a sed pattern> <the line's end>: writes the version between the two, and
# fails if the file has no such line, so a line that changed shape isn't passed over in silence.
set_line() {
    local file=$1 start=$2 end=$3
    grep -q "^[[:space:]]*$start.*$end\$" "$file" || { echo "set-version: $file has no line for the version: ${start//\\/}<version>$end" >&2; exit 1; }
    # -i with a suffix, and the copy removed: the one form that both BSD sed (macOS) and GNU sed take.
    sed -i.bak "s/^\([[:space:]]*$start\).*$end\$/\1$version$end/" "$file"
    rm -f "$file.bak"
}

set_line "$repo_dir/kmp/sdk/gradle.properties" 'version=' ''
set_line "$demo_dir/settings.gradle.kts" 'id("com\.lokalapps\.sdk\.payment\.settings") version "' '"'
set_line "$demo_dir/gradle/libs.versions.toml" 'lokalPaymentSdk = "' '"'
node - "$rn_dir/lokal-payment-expo-sdk/package.json" "$rn_dir/expo-consumer/package.json" "$version" "$PACKAGE" <<'NODE'
const fs = require('fs');
const [packageFile, appFile, version, name] = process.argv.slice(2);
const edit = (file, change) => {
  const json = JSON.parse(fs.readFileSync(file, 'utf8'));
  change(json);
  fs.writeFileSync(file, JSON.stringify(json, null, 2) + '\n');
};
edit(packageFile, (pkg) => { pkg.version = version; });
edit(appFile, (app) => { app.dependencies[name] = version; });
NODE
(cd "$rn_dir" && npm install --no-audit --no-fund > /dev/null)
# npm can be set not to write the lock file, and then leaves it on the old version without a word.
node - "$rn_dir/package-lock.json" "$version" "$PACKAGE" <<'NODE'
const fs = require('fs');
const [lockFile, version, name] = process.argv.slice(2);
const packages = JSON.parse(fs.readFileSync(lockFile, 'utf8')).packages || {};
const kept = [
  (packages['lokal-payment-expo-sdk'] || {}).version,
  ((packages['expo-consumer'] || {}).dependencies || {})[name],
];
if (!kept.every((value) => value === version)) {
  console.error(`set-version: npm install left react-native/package-lock.json without ${version}. Is npm set not to write the lock file (package-lock=false)?`);
  process.exit(1);
}
NODE
