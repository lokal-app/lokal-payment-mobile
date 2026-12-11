#!/usr/bin/env bash
# Checks how a change to main changes Payment's version, if it does.
#
#   scripts/check-version-change.sh <base> [--each-commit]
#
# The version main has is the last one released, and it changes in two ways only:
#
# - A release sets the next version, in a pull request that changes nothing but the version: that's what
#   scripts/release-payment.sh opens. So every version is one commit, and nothing else rides in with it. A final
#   release's also has the version's heading in CHANGELOG.md, below "Unreleased".
# - A change that means to break the API sets the next line's placeholder, 2.0.0-dev after any 1.x, in the same pull
#   request. It says the next release is a major one, which is what lets the change past the API check
#   (scripts/check-api-since-release.sh). A placeholder is never released: the release sets a real 2.x over it.
#   Until the line main is on has a final release (before 1.0.0, and again before 2.0.0) there's no API to break
#   yet, and no placeholder.
#
# Anything else fails here, with what to do about it. <base> is the commit main was at: the change is <base>..HEAD,
# taken as one. With --each-commit every commit since <base> is taken by itself, for a push that brought several
# pull requests.
#
# CI runs it on every change to main (.github/workflows/ci.yml).
set -euo pipefail

repo_dir="$(cd "$(dirname "$0")/.." && pwd)"
cd "$repo_dir"

# Where the version is kept: what scripts/set-version.sh writes, and the changelog, where scripts/release-payment.sh
# writes a final release's heading.
CHANGELOG=CHANGELOG.md
VERSION_FILES=(
    kmp/sdk/gradle.properties
    react-native/lokal-payment-expo-sdk/package.json
    react-native/expo-consumer/package.json
    react-native/package-lock.json
    kmp/compose-consumer/settings.gradle.kts
    kmp/compose-consumer/gradle/libs.versions.toml
    "$CHANGELOG"
)

base=${1:-}
each=false
[ "${2:-}" != --each-commit ] || each=true
[ -n "$base" ] && { [ $# -eq 1 ] || { $each && [ $# -eq 2 ]; }; } \
    || { echo "usage: scripts/check-version-change.sh <base> [--each-commit]" >&2; exit 2; }
git rev-parse -q --verify "$base^{commit}" > /dev/null || { echo "check-version-change: $base isn't a commit here" >&2; exit 2; }

# Nothing, for a commit that doesn't have the file: one from before the version was kept there.
version_at() {
    { git show "$1:kmp/sdk/gradle.properties" 2> /dev/null || true; } | sed -n 's/^version=//p'
}
# The version lines a commit has, as they are, in every form a properties file takes a key in: "version=", and
# also "version = ", "version:" and "version " with a space. An empty one counts: it's the last that the build takes.
entries_at() {
    { git show "$1:kmp/sdk/gradle.properties" 2> /dev/null || true; } | grep -E '^[[:space:]]*version([[:space:]=:]|$)' || true
}
# The other files that keep the version, with the line each has for it. The lock file is held by the test app's
# entry for the package: a bare "version" line there could be any package's.
pins() {
    cat <<PINS
react-native/lokal-payment-expo-sdk/package.json|"version": "$1"
react-native/lokal-payment-expo-sdk/package.json|"nativeVersion": "$1"
react-native/expo-consumer/package.json|"@lokal-dev/react-native-payment": "$1"
react-native/package-lock.json|"@lokal-dev/react-native-payment": "$1"
kmp/compose-consumer/settings.gradle.kts|id("com.lokalapps.sdk.payment.settings") version "$1"
kmp/compose-consumer/gradle/libs.versions.toml|lokalPaymentSdk = "$1"
PINS
}
# json_without_version <commit> <file>: a JSON file as that commit has it, without the fields the version is kept in
# there, each by its place in the file: a field of the same name anywhere else stays. Nothing, for a file the commit
# doesn't have or that isn't JSON.
json_without_version() {
    { git show "$1:$2" 2> /dev/null || true; } | node -e '
        const file = process.argv[1];
        const name = "@lokal-dev/react-native-payment";
        let text = "";
        process.stdin.on("data", (chunk) => (text += chunk)).on("end", () => {
            let json;
            try { json = JSON.parse(text); } catch (error) { return; }
            const drop = (object, key) => { if (object && typeof object === "object") delete object[key]; };
            if (file.endsWith("lokal-payment-expo-sdk/package.json")) {
                drop(json, "version");
                drop(json.lokalPaymentSdk, "nativeVersion");
            } else if (file.endsWith("expo-consumer/package.json")) {
                drop(json.dependencies, name);
            } else if (file.endsWith("package-lock.json")) {
                const packages = json.packages || {};
                drop(packages["lokal-payment-expo-sdk"], "version");
                drop((packages["expo-consumer"] || {}).dependencies, name);
            }
            console.log(JSON.stringify(json, null, 2));
        });' "$2" 2> /dev/null || true
}
# pins_missing <commit> <version>: the files that commit has without their line for <version>, one a line.
pins_missing() {
    local file line
    while IFS='|' read -r file line; do
        { git show "$1:$file" 2> /dev/null || true; } | grep -F -- "$line" > /dev/null || echo "$file, which has no $line"
    done < <(pins "$2")
}
# check_pins <commit> <old> <new>: says which of them the commit leaves without <new> and returns 1, or returns 0.
check_pins() {
    local to=$1 old=$2 new=$3 missing
    missing="$(pins_missing "$to" "$new")"
    [ -n "$missing" ] || return 0
    if [ "$old" = "$new" ]; then
        cat <<MESSAGE
This change leaves Payment's version at $new in kmp/sdk/gradle.properties, and changes it somewhere else it's kept:

$(sed 's/^/  /' <<< "$missing")

Why this fails
  The version is kept in several files, and they agree: the React Native package, the test app and the demo are
  all on the version main is at.

How to pass
  Put them back with the script, which writes them all:
      scripts/set-version.sh $new
MESSAGE
        return 1
    fi
    cat <<MESSAGE
This change sets Payment's version from $old to $new in kmp/sdk/gradle.properties, and not everywhere it's kept:

$(sed 's/^/  /' <<< "$missing")

Why this fails
  The version is kept in several files, and a release needs them to agree: the React Native package would be
  published as one version and take the Kotlin SDK at another.

How to pass
  Set it with the script, which writes them all:
      scripts/set-version.sh $new
MESSAGE
    return 1
}
line_of() {
    [[ $1 =~ ^([0-9]+)\.([0-9]+)\. ]]
    if [ "${BASH_REMATCH[1]}" = 0 ]; then echo "0.${BASH_REMATCH[2]}"; else echo "${BASH_REMATCH[1]}"; fi
}
# One line holding one version.
is_version() {
    [ "$(grep -c . <<< "$1")" = 1 ] && [[ $1 =~ ^[0-9]+\.[0-9]+\.[0-9]+(-[0-9A-Za-z.-]+)?$ ]]
}
next_line_version() {
    [[ $1 =~ ^([0-9]+)\.([0-9]+)\. ]]
    if [ "${BASH_REMATCH[1]}" = 0 ]; then echo "0.$((BASH_REMATCH[2] + 1)).0"; else echo "$((BASH_REMATCH[1] + 1)).0.0"; fi
}

# Checks the change <from>..<to>. Says what's wrong and returns 1, or returns 0.
check() {
    local from=$1 to=$2 old new entries others placeholder released tag tagged file stray
    old="$(version_at "$from")"
    new="$(version_at "$to")"
    # A commit from before the version was kept here has none: nothing to compare.
    [ -n "$old" ] || return 0
    if [ -z "$new" ]; then
        cat <<MESSAGE
This change takes Payment's version, $old, out of kmp/sdk/gradle.properties.

Why this fails
  That file's version= line is where the version is kept: the build, the release scripts and these checks
  read it there.

How to pass
  Put the line back as it was:
      version=$old
MESSAGE
        return 1
    fi
    # Unchanged, with the lines it had: a second line, even an empty one after the first, is a change.
    entries="$(entries_at "$to" | grep -c '' || true)"
    if [ "$old" = "$new" ] && { [ "$entries" = 1 ] || [ "$(entries_at "$from")" = "$(entries_at "$to")" ]; }; then
        # The other files still have it too: a change that moved one of them alone would leave a pin on a version
        # main isn't at. One made before the pins were kept in step has nothing to hold.
        if is_version "$new" && [ -z "$(pins_missing "$from" "$old")" ]; then
            check_pins "$to" "$old" "$new"
            return
        fi
        return 0
    fi
    # One line, and a version: the checks below, and everything that reads the file, take it for one.
    if [ "$entries" != 1 ] || ! is_version "$new"; then
        cat <<MESSAGE
This change leaves kmp/sdk/gradle.properties with this for Payment's version:

$(entries_at "$to" | sed 's/^/  /')

Why this fails
  The version is one version= line holding one version, such as 1.2.0 or 1.2.0-rc.1. With two lines, the
  build takes the last, and these checks can't tell which is meant.

How to pass
  Leave one line, with the version main has$(is_version "$old" && printf ':\n      version=%s' "$old" || echo .)
MESSAGE
        return 1
    fi
    # What main had wasn't a version: only a push round these checks leaves that, and this change puts it right.
    is_version "$old" || return 0

    if [[ $new == *-dev ]]; then
        if [[ $old == *-dev ]]; then
            cat <<MESSAGE
This change sets Payment's version from $old to $new.

Why this fails
  main is at a placeholder already: $old says the next release is a major one, and that's all a placeholder
  says. There's nothing for another one to add.

How to pass
  Leave the version as it is:
      scripts/set-version.sh $old
  To release, run scripts/release-payment.sh with a real version of the $(line_of "$old").x line.
MESSAGE
            return 1
        fi
        placeholder="$(next_line_version "$old")-dev"
        # A placeholder lets a change break the API of a final release of the line main is on. Before that line has
        # one (at 1.0.0-rc.1, and again at 2.0.0-rc.1) its API may change as it is, and the next line's placeholder
        # would only keep that final release from being made: from a main at 2.0.0-dev, 1.0.0 can't be released.
        # A final version on main is a final release, or one being made: its tag comes after its commit merges.
        # Any final release of the line will do, not the nearest tag: that may be another line's, merged in.
        released=''
        if [[ $old != *-* ]]; then
            released=$old
        else
            while IFS= read -r tag; do
                tagged=${tag#payment-v}
                [[ $tagged =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || continue
                [ "$(line_of "$tagged")" != "$(line_of "$old")" ] || { released=$tagged; break; }
            done < <(git tag --merged "$to" --list 'payment-v*')
        fi
        if [ -z "$released" ]; then
            cat <<MESSAGE
This change sets Payment's version from $old to $new.

Why this fails
  A -dev version is the placeholder a change sets to break the API of a final release. main is at $old, and no
  final release of the $(line_of "$old").x line is tagged before this commit: until ${old%%-*} is out, that line's API may
  change without a placeholder, and the next line's would keep ${old%%-*} from being released.

How to pass
  Leave the version as it is:
      scripts/set-version.sh $old
  The change itself needs nothing more. If that line does have a final release and its tag is missing here,
  fetch the tags and run this again: git fetch --tags

More: "The public API" in CONTRIBUTING.md.
MESSAGE
            return 1
        fi
        if [ "$new" = "$placeholder" ]; then
            check_pins "$to" "$old" "$new"
            return
        fi
        cat <<MESSAGE
This change sets Payment's version from $old to $new.

Why this fails
  A -dev version is a placeholder with one meaning: the next release is a major one, and the API may break. It's
  never released. The version on main is $old, so the only placeholder there can be is $placeholder.

How to pass: choose one
  1. You mean to break the API:
         scripts/set-version.sh $placeholder
  2. You don't:
         scripts/set-version.sh $old
     A version that isn't a placeholder is set by releasing it: scripts/release-payment.sh <version>.
MESSAGE
        return 1
    fi

    # A real version. After a placeholder, it's one of the line the placeholder declared.
    if [[ $old == *-dev ]] && [ "$(line_of "$new")" != "$(line_of "$old")" ]; then
        cat <<MESSAGE
This change sets Payment's version from $old to $new.

Why this fails
  main is at $old: a change that broke the API said, with that placeholder, that the next release is a major
  one. $new isn't on the $(line_of "$old").x line, so an app would take it as an update within the line it's on, and break.

How to pass
  Release a version of the $(line_of "$old").x line, or a pre-release of one:
      scripts/release-payment.sh ${old%-dev}
MESSAGE
        return 1
    fi

    # Only a release sets a real version, and a release changes nothing else: no other file, and in the files that
    # keep the version, no line but the ones scripts/set-version.sh writes. A line that went is one of those with
    # the old version, and a line that came is one with the new.
    others="$(git diff --name-only "$from" "$to" | grep -vxF "$(printf '%s\n' "${VERSION_FILES[@]}")" || true)"
    for file in "${VERSION_FILES[@]}"; do
        if [ "$file" = "$CHANGELOG" ]; then
            # For a final version the changelog is exactly what scripts/release-payment.sh makes of it: the version's
            # heading, once, straight below "Unreleased". Without it, or with it anywhere else, the release's lines
            # would stay under "Unreleased". A pre-release leaves the changelog as it was.
            if [[ $new != *-* ]]; then
                if diff -q \
                    <(git show "$from:$file" 2> /dev/null | awk -v heading="## $new" '{ print } $0 == "## Unreleased" && !done { print ""; print heading; done = 1 }') \
                    <(git show "$to:$file" 2> /dev/null) > /dev/null; then
                    continue
                fi
                others="${others:+$others
}$file, which should gain the heading \"## $new\" straight below \"## Unreleased\" and nothing else"
                continue
            fi
            git diff --quiet "$from" "$to" -- "$file" && continue
            others="${others:+$others
}$file, which a pre-release doesn't change"
            continue
        fi
        # The JSON files are compared as JSON with the version's own fields set aside: a line that reads
        # "version": "<the version>" could be any object's.
        case "$file" in *.json)
            if ! diff -q <(json_without_version "$from" "$file") <(json_without_version "$to" "$file") > /dev/null; then
                others="${others:+$others
}$file, in more than the version's fields"
            fi
            continue ;;
        esac
        stray="$(git diff --unified=0 "$from" "$to" -- "$file" | awk -v old="$old" -v new="$new" '
            function version_line(line, version,    name, i) {
                sub(/^[[:space:]]+/, "", line); sub(/,?[[:space:]]*$/, "", line)
                if (line == "version=" version) return 1
                # The two pins of the Compose demo.
                if (line == "id(\"com.lokalapps.sdk.payment.settings\") version \"" version "\"") return 1
                if (line == "lokalPaymentSdk = \"" version "\"") return 1
                names[1] = "version"; names[2] = "nativeVersion"; names[3] = "@lokal-dev/react-native-payment"
                for (i = 1; i <= 3; i++) if (line == "\"" names[i] "\": \"" version "\"") return 1
                return 0
            }
            /^(---|\+\+\+) / { next }
            /^-/ { if (!version_line(substr($0, 2), old)) print }
            /^\+/ { if (!version_line(substr($0, 2), new)) print }
        ')"
        [ -z "$stray" ] || others="${others:+$others
}$file, in lines that aren't the version's"
    done
    if [ -z "$others" ]; then
        check_pins "$to" "$old" "$new"
        return
    fi
    echo "This change sets Payment's version from $old to $new, and also changes $(grep -c . <<< "$others") other thing(s):"
    echo
    sed 's/^/  /' <<< "$others" | sed -n '1,10p'
    [ "$(grep -c . <<< "$others")" -le 10 ] || echo "  ... and $(($(grep -c . <<< "$others") - 10)) more"
    cat <<MESSAGE

Why this fails
  A version is set by releasing it, in a pull request that changes nothing but the version: the one
  scripts/release-payment.sh opens. That keeps each version to one commit, with nothing else in it.

How to pass: choose one
  1. You didn't mean to change the version:
         scripts/set-version.sh $old
  2. You want to release $new:
     merge this without the version change (the command above), then run
         scripts/release-payment.sh $new
  3. You mean to break the API:
     set the placeholder, not a version:
         scripts/set-version.sh $(next_line_version "$old")-dev

More: "The public API" in CONTRIBUTING.md.
MESSAGE
    return 1
}

if $each; then
    # Oldest first, along main: what each pull request merged as.
    previous=$base
    for commit in $(git rev-list --reverse --first-parent "$base..HEAD"); do
        check "$previous" "$commit" || { echo; echo "(in $(git log -1 --format='%h %s' "$commit"))"; exit 1; }
        previous=$commit
    done
else
    check "$base" HEAD || exit 1
fi
new="$(version_at HEAD)"
old="$(version_at "$base")"
if [ "$old" = "$new" ]; then
    echo "Payment's version is unchanged: ${new:-none}."
elif [ -z "$old" ] || [ -z "$new" ]; then
    echo "Payment's version is ${new:-not kept here}; $base has ${old:-none} to compare it with."
else
    echo "Payment's version goes from $old to $new, as a $([[ $new == *-dev ]] && echo "placeholder for a major release" || echo release) does."
fi
