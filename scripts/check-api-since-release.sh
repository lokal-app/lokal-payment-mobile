#!/usr/bin/env bash
# Checks Payment's public API against the last final release.
#
#   scripts/check-api-since-release.sh <version> [--merging]
#
# Within a line (0.<minor> before 1.0, the major version after) Payment only adds API: an app built on an earlier
# release of the line takes a later one with no change to its code. This compares the API files with those of the
# last final release's tag before HEAD (payment-v*), uncommitted changes included: Kotlin's (kmp/sdk/**/api/, which
# checkKotlinAbi keeps in step with the code) and the React Native package's JS
# (react-native/lokal-payment-expo-sdk/api/, which the package's tests keep in step). A removed or changed line
# fails, unless <version> starts a new line. A changed line shows as removed, so a compatible change to a line, such
# as a class gaining a supertype, needs a new line too.
#
# A pre-release (1.0.0-rc.1) promises nothing, and isn't compared with: what a release candidate shows to be wrong can
# still be put right, until the version is final.
#
# What Payment runs on is held the same way: the lowest Expo SDK (the expo range in the React Native package's
# peerDependencies). An app on it would stop building if it were raised, so within a line it isn't: lowering is
# fine. The lowest iOS isn't Payment's to set: it takes Core's.
#
# A release that adds API isn't a patch: after 1.0.0, what gains a line is 1.1.0, not 1.0.1. That's checked for
# <version> too, unless --merging is given.
#
# scripts/release-payment.sh runs it, for the version being released, before it changes anything. CI runs it with
# --merging on every change to main (.github/workflows/ci.yml), for the version main has:
# a change that takes API away fails there, and not at the next release, unless it sets the version to the next
# line's placeholder (2.0.0-dev), which says the break is meant. What a change adds is no concern there, since the
# version it will be released as isn't chosen yet.
set -euo pipefail

repo_dir="$(cd "$(dirname "$0")/.." && pwd)"
cd "$repo_dir"

version=${1:-}
merging=false
[ "${2:-}" != --merging ] || merging=true
[[ $version =~ ^[0-9]+\.[0-9]+\.[0-9]+(-[0-9A-Za-z.-]+)?$ ]] && { [ $# -le 1 ] || { $merging && [ $# -eq 2 ]; }; } \
    || { echo "usage: scripts/check-api-since-release.sh <version> [--merging]" >&2; exit 2; }

line_of() {
    [[ $1 =~ ^([0-9]+)\.([0-9]+)\. ]]
    if [ "${BASH_REMATCH[1]}" = 0 ]; then echo "0.${BASH_REMATCH[2]}"; else echo "${BASH_REMATCH[1]}"; fi
}
next_line_version() {
    [[ $1 =~ ^([0-9]+)\.([0-9]+)\. ]]
    if [ "${BASH_REMATCH[1]}" = 0 ]; then echo "0.$((BASH_REMATCH[2] + 1)).0"; else echo "$((BASH_REMATCH[1] + 1)).0.0"; fi
}
# 1.4 for 1.4.2 and for 1.4.0-rc.1: what a patch release keeps.
minor_of() {
    [[ $1 =~ ^([0-9]+\.[0-9]+)\. ]]
    echo "${BASH_REMATCH[1]}"
}
next_minor_version() {
    [[ $1 =~ ^([0-9]+)\.([0-9]+)\. ]]
    echo "${BASH_REMATCH[1]}.$((BASH_REMATCH[2] + 1)).0"
}

# The release being made may already be tagged on HEAD, when an earlier run stopped after tagging: that tag isn't the
# last release, it's this one. Anywhere else, <version>'s tag is a release like any other: on main after <version>
# is out, it's the one to compare with.
own_tags=()
if [ "$(git rev-parse -q --verify "refs/tags/payment-v$version^{commit}" || true)" = "$(git rev-parse HEAD)" ]; then
    own_tags+=(--exclude "payment-v$version")
fi
# A final release's tag has no "-" after its version; a pre-release's has (payment-v1.0.0-rc.1).
# ${own_tags[@]+...}: bash before 4.4 takes an empty array for an unset variable.
if ! previous_tag="$(git describe --tags --abbrev=0 --match 'payment-v*' \
    --exclude 'payment-v*-*' ${own_tags[@]+"${own_tags[@]}"} HEAD 2> /dev/null)"; then
    echo "No final release of Payment before this to compare the API with: until one is out, the API may change."
    exit 0
fi
# The nearest final release may be another line's, where a line's fixes are merged in: 2.0.0 is then nearer than
# 1.4.0 when 1.4.1 is checked. So the last final release of <version>'s own line is taken when HEAD has one, and
# the nearest only when it has none, which is when <version> starts its line.
own_line=''
while IFS= read -r tag; do
    [[ ${tag#payment-v} =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || continue
    [ "$tag" != "${own_tags[1]:-}" ] || continue
    [ "$(line_of "${tag#payment-v}")" = "$(line_of "$version")" ] || continue
    own_line=$tag
done < <(git tag --merged HEAD --list 'payment-v*' --sort=version:refname)
[ -z "$own_line" ] || previous_tag=$own_line
previous=${previous_tag#payment-v}

# An API file git doesn't know yet isn't in a diff, so its lines would count as neither added nor removed.
untracked="$(git ls-files --others --exclude-standard -- ':(glob)kmp/sdk/**/api/**' ':(glob)react-native/lokal-payment-expo-sdk/api/**')"
if [ -n "$untracked" ]; then
    echo "These API files aren't added to git yet, so they can't be compared with $previous:"
    echo
    sed 's/^/  /' <<< "$untracked"
    echo
    echo "How to pass"
    echo "  git add them, then run this again."
    exit 1
fi

# Every line the API files lost since then, and every line they gained, as "<file>: <line>". Comments and blank
# lines aren't API. -M pairs a file with itself where its module's folder moved, so it still compares line by line
# (1%: a file that changed a lot since must still pair with itself, not count as wholly removed).
changed() {
    git diff --unified=0 -M1% "$previous_tag" -- ':(glob)kmp/sdk/**/api/**' \
        ':(glob)react-native/lokal-payment-expo-sdk/api/**' | awk -v sign="$1" '
        /^diff --git / { file = $4; sub(/^b\//, "", file); next }
        /^(---|\+\+\+) / { next }
        substr($0, 1, 1) == sign {
            line = substr($0, 2)
            if (line ~ /^[[:space:]]*(\/\/.*)?$/) next
            sub(/^[[:space:]]+/, "", line)
            print file ": " line
        }
    '
}
removed="$(changed -)"
added="$(changed +)"
count() { grep -c . <<< "$1" || true; }
# Up to twenty of them: a release can add hundreds.
listed() {
    sed 's/^/  /' <<< "$1" | sed -n '1,20p'
    [ "$(count "$1")" -le 20 ] || echo "  ... and $(($(count "$1") - 20)) more"
}

if [ -n "$removed" ] && [ "$(line_of "$version")" = "$(line_of "$previous")" ]; then
    echo "Payment's public API lost $(count "$removed") line(s) since $previous, the last final release:"
    echo
    listed "$removed"
    cat <<MESSAGE

Why this fails
  Payment $(line_of "$previous").x only adds to its API. An app built on Payment $previous may use what was removed, and it
  takes a later $(line_of "$previous").x as an update that needs no change: it would stop building, or fail when it runs,
  where its JS reads a field that's gone. A changed line counts as removed, because the old form is gone.

How to pass: choose one
  1. You didn't mean to remove it:
     put it back. To rename or replace something, keep the old one, marked @Deprecated, and add the new one
     beside it.
  2. You mean to break the API:
     in the same pull request, run
         scripts/set-version.sh $(next_line_version "$previous")-dev
     That says the next release is a major one: $(next_line_version "$previous"), or a pre-release of it. It's a maintainer's
     decision.

More: "The public API" in CONTRIBUTING.md.
MESSAGE
    exit 1
fi

# What Payment runs on: the lowest Expo SDK, at a commit, or in the working tree when none is given. Nothing, where
# the file doesn't say it in the form written here.
EXPO_MINIMUM_FILE=react-native/lokal-payment-expo-sdk/package.json
file_at() {
    if [ -n "$2" ]; then git show "$2:$1" 2> /dev/null || true; else cat "$1" 2> /dev/null || true; fi
}
# Read as JSON, from peerDependencies alone: a line of the same shape under another key isn't the range apps meet.
expo_minimum() {
    file_at "$EXPO_MINIMUM_FILE" "${1:-}" | node -e '
        let text = "";
        process.stdin.on("data", (chunk) => (text += chunk)).on("end", () => {
            let range = "";
            try { range = JSON.parse(text).peerDependencies.expo; } catch (error) {}
            const match = /^>=([0-9][0-9.]*)$/.exec(typeof range === "string" ? range : "");
            if (match) console.log(match[1]);
        });' 2> /dev/null || true
}
# Whether version $2 is later than $1, part by part as numbers: 54.10 is later than 54.2, and 54.0.0 is 54.0.
later() {
    local before now i
    IFS=. read -r -a before <<< "$1"
    IFS=. read -r -a now <<< "$2"
    for ((i = 0; i < ${#before[@]} || i < ${#now[@]}; i++)); do
        [ "$((10#${now[i]:-0}))" -eq "$((10#${before[i]:-0}))" ] && continue
        [ "$((10#${now[i]:-0}))" -gt "$((10#${before[i]:-0}))" ]
        return
    done
    return 1
}
# check_minimum <what> <where it's written> <at the last release> <now>
check_minimum() {
    local what=$1 where=$2 before=$3 now=$4
    # The last release didn't say it this way: nothing to hold this one to.
    [ -n "$before" ] || return 0
    if [ -z "$now" ]; then
        cat <<MESSAGE
$what can't be read. It was $before in $previous, the last final release.

Why this fails
  Within Payment $(line_of "$previous").x it isn't raised, and this check reads it from $where
  to see that. It isn't there in the form the check reads, so the rule would go unchecked.

How to pass
  Write it there as it was, or change scripts/check-api-since-release.sh along with where it's kept.

More: "What Payment runs on" in CONTRIBUTING.md.
MESSAGE
        return 1
    fi
    later "$before" "$now" || return 0
    cat <<MESSAGE
$what goes from $before to $now since $previous, the last final release.

Why this fails
  An app on $before uses Payment $(line_of "$previous").x today. With this change, a later $(line_of "$previous").x would stop it from building,
  and it could only go on by dropping what it supports. Within a major version what Payment runs on is never
  raised; lowering it is fine.

How to pass: choose one
  1. You didn't mean to raise it:
     put $before back, in $where.
  2. You mean to raise it:
     in the same pull request, run
         scripts/set-version.sh $(next_line_version "$previous")-dev
     That says the next release is a major one: $(next_line_version "$previous"), or a pre-release of it. It's a maintainer's
     decision.

More: "What Payment runs on" in CONTRIBUTING.md.
MESSAGE
    return 1
}
if [ "$(line_of "$version")" = "$(line_of "$previous")" ]; then
    check_minimum "The lowest Expo SDK the React Native package supports" "$EXPO_MINIMUM_FILE (peerDependencies.expo, as \">=<version>\")" \
        "$(expo_minimum "$previous_tag")" "$(expo_minimum)" || exit 1
fi

# A patch release keeps the API as it was: it's the one an app takes without a second thought.
if ! $merging && [ -n "$added" ] && [[ $previous != 0.* ]] && [ "$(minor_of "$version")" = "$(minor_of "$previous")" ]; then
    echo "Payment's public API gained $(count "$added") line(s) since $previous, the last final release:"
    echo
    listed "$added"
    cat <<MESSAGE

Why this fails
  $version would be a patch release of $(minor_of "$previous"), and a patch release doesn't change the API. A release that
  adds to it is a minor one.

How to pass
  Release the next minor version, or a pre-release of it:
      scripts/release-payment.sh $(next_minor_version "$previous")

More: "The public API" in CONTRIBUTING.md.
MESSAGE
    exit 1
fi

if [ -n "$removed" ]; then
    echo "Payment's API lost $(count "$removed") line(s) since $previous, the last final release:"
    listed "$removed"
    echo "$version is on the $(line_of "$version") line, so that's allowed: an app moves to a new line by choice."
    exit 0
fi
echo "Payment's API only grew since $previous, the last final release, so apps built on it take $version as it is."
