#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
#
# Tests of scripts/mupdf-version-watch.sh (POSIX shell, no dependency beyond git).
# Run: ./scripts/test-mupdf-version-watch.sh   (exit code 0 when every test passes)
# The CI runs it, and so does the watch workflow before it trusts the script.
set -eu

HERE=$(cd "$(dirname "$0")" && pwd)
WATCH="$HERE/mupdf-version-watch.sh"
WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT

failures=0
total=0

# check_equal NAME EXPECTED ACTUAL
check_equal() {
    total=$((total + 1))
    if [ "$2" = "$3" ]; then
        echo "ok   $1"
    else
        echo "FAIL $1: expected '$2', got '$3'"
        failures=$((failures + 1))
    fi
}

# latest_of "tag tag ..." prints the latest release, or NONE when the script fails.
latest_of() {
    printf '%s\n' "$1" | tr ' ' '\n' | "$WATCH" latest 2>/dev/null || echo NONE
}

# newer CURRENT CANDIDATE prints yes or no.
newer() {
    if "$WATCH" is-newer "$1" "$2"; then echo yes; else echo no; fi
}

# --- latest ---------------------------------------------------------------------------------

check_equal "latest picks the highest patch" 1.28.7 "$(latest_of '1.28.5 1.28.7 1.28.6')"
check_equal "latest compares numerically, 1.28.10 above 1.28.9" 1.28.10 "$(latest_of '1.28.9 1.28.10 1.28.2')"
check_equal "latest compares the minor numerically" 1.30.0 "$(latest_of '1.9.0 1.30.0 1.4.1')"
check_equal "latest ignores release candidates" 1.28.6 "$(latest_of '1.28.6 1.29.0-rc1 1.29.0-rc2')"
check_equal "latest ignores Artifex's other tags" 1.27.2 \
    "$(latest_of '1.27.2 android-release-60 gsview-0 internal-rf2.4.1 ios-ice')"
check_equal "latest of a single tag" 1.0.0 "$(latest_of '1.0.0')"
check_equal "latest of an empty list fails" NONE "$(latest_of '')"
check_equal "latest of only release candidates fails" NONE "$(latest_of '1.29.0-rc1 1.29.0-rc2')"

lsremote=$(printf '%s\n' \
    'aaaa	refs/tags/1.28.6' \
    'bbbb	refs/tags/1.28.6^{}' \
    'cccc	refs/tags/1.28.10' \
    'dddd	refs/tags/1.29.0-rc1' \
    'eeee	refs/tags/android-release-60')
check_equal "latest reads git ls-remote output, peeled tags included" 1.28.10 \
    "$(printf '%s\n' "$lsremote" | "$WATCH" latest)"

# --- is-newer -------------------------------------------------------------------------------

check_equal "equal versions are not newer" no "$(newer 1.28.6 1.28.6)"
check_equal "a higher patch is newer" yes "$(newer 1.28.6 1.28.7)"
check_equal "a lower patch is not newer" no "$(newer 1.28.7 1.28.6)"
check_equal "1.28.10 is newer than 1.28.9" yes "$(newer 1.28.9 1.28.10)"
check_equal "1.28.9 is not newer than 1.28.10" no "$(newer 1.28.10 1.28.9)"
check_equal "a higher minor is newer" yes "$(newer 1.28.6 1.29.0)"
check_equal "a higher minor wins over a lower patch" no "$(newer 1.29.0 1.28.99)"
check_equal "a higher major is newer" yes "$(newer 1.28.6 2.0.0)"

# --- pinned ---------------------------------------------------------------------------------

cat >"$WORK/libs.versions.toml" <<'EOF'
[versions]
# MuPDF version pinned by the submodule.
mupdf = "1.28.6"
mupdfOther = "9.9.9"
EOF
check_equal "pinned reads the mupdf version" 1.28.6 "$("$WATCH" pinned "$WORK/libs.versions.toml")"

printf '[versions]\nkotlin = "2.0.0"\n' >"$WORK/no-mupdf.toml"
total=$((total + 1))
if "$WATCH" pinned "$WORK/no-mupdf.toml" >/dev/null 2>&1; then
    echo "FAIL pinned fails when the version is missing"
    failures=$((failures + 1))
else
    echo "ok   pinned fails when the version is missing"
fi

check_equal "pinned of the real project matches the release format" yes \
    "$("$WATCH" pinned | grep -Eq '^[0-9]+\.[0-9]+\.[0-9]+$' && echo yes || echo no)"

# --- upstream-url ---------------------------------------------------------------------------

check_equal "upstream-url of the real project is Artifex's repository" \
    https://github.com/ArtifexSoftware/mupdf.git "$("$WATCH" upstream-url)"

# --- check, end to end against a local repository ---------------------------------------------

# check runs from the project root (it reads the real gradle/libs.versions.toml), so the fake
# upstream only needs tags. The pinned version is read, not assumed.
pinned=$("$WATCH" pinned)
major=${pinned%%.*}
rest=${pinned#*.}
minor=${rest%%.*}
patch=${pinned##*.}
git init --quiet "$WORK/upstream"
git -C "$WORK/upstream" -c user.name=t -c user.email=t@example.invalid \
    commit --quiet --allow-empty -m init

for tag in "$pinned" "$major.$minor.$((patch - 1))" "$major.$((minor + 1)).0-rc1" android-release-60; do
    git -C "$WORK/upstream" tag "$tag" 2>/dev/null || true
done
check_equal "check reports up to date when the pinned tag is the latest" \
    "pinned=$pinned latest=$pinned outdated=false" \
    "$("$WATCH" check "$WORK/upstream" | tr '\n' ' ' | sed 's/ $//')"

next="$major.$minor.$((patch + 1))"
git -C "$WORK/upstream" tag "$next"
check_equal "check reports an outdated pin when a newer release exists" \
    "pinned=$pinned latest=$next outdated=true" \
    "$("$WATCH" check "$WORK/upstream" | tr '\n' ' ' | sed 's/ $//')"

git init --quiet "$WORK/empty"
total=$((total + 1))
if "$WATCH" check "$WORK/empty" >/dev/null 2>&1; then
    echo "FAIL check fails when upstream has no tag"
    failures=$((failures + 1))
else
    echo "ok   check fails when upstream has no tag"
fi

# --- issue-body -----------------------------------------------------------------------------

body=$("$WATCH" issue-body 1.28.6 1.28.7)
for expected in \
    'releases/tag/1.28.7' \
    'compare/1.28.6...1.28.7' \
    'AGPL' \
    'verifyMupdfVersion' \
    'core:pdf:connectedDebugAndroidTest' \
    'git -C third-party/mupdf/libmupdf checkout 1.28.7'; do
    total=$((total + 1))
    if printf '%s\n' "$body" | grep -Fq -- "$expected"; then
        echo "ok   issue-body mentions $expected"
    else
        echo "FAIL issue-body mentions $expected"
        failures=$((failures + 1))
    fi
done

echo
echo "$((total - failures))/$total tests passed"
[ "$failures" -eq 0 ]
