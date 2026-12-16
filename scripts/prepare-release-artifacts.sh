#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
#
# Checks the signed release outputs of :app and prepares them for publication (ADR 0035,
# docs/publication.md). Run after `./gradlew :app:assembleRelease` and `./gradlew :app:bundleRelease`,
# both with the signing settings. Used by .github/workflows/release.yml; also works locally (Linux,
# macOS, Git Bash on Windows) with ANDROID_HOME (or ANDROID_SDK_ROOT) set and a JDK on the PATH.
#
# Usage: scripts/prepare-release-artifacts.sh <ref type> <ref name> <output directory>
#   ref type, ref name: GITHUB_REF_TYPE and GITHUB_REF_NAME; for a tag, the tag must be v<versionName>.
#
# Fails if an APK or the bundle is missing or unsigned, if an ABI is missing, if the bundle has no
# Baseline Profile, or if a forbidden permission appears. Writes:
#   <output>/github/lutrin-<version>-<abi>.apk and SHA256SUMS.txt   (draft GitHub release)
#   <output>/play/lutrin-<version>.aab and SHA256SUMS.txt           (Google Play, by hand)
#   <output>/release-notes.md                                       (body of the draft release)
set -euo pipefail

if [ $# -ne 3 ]; then
    echo "Usage: $0 <ref type> <ref name> <output directory>" >&2
    exit 2
fi
ref_type=$1
ref_name=$2
out=$3

root=$(cd "$(dirname "$0")/.." && pwd)
apk_dir="$root/app/build/outputs/apk/release"
bundle="$root/app/build/outputs/bundle/release/app-release.aab"
abis=(armeabi-v7a arm64-v8a x86_64)
# Same list as FORBIDDEN_PERMISSIONS (build-logic, ForbiddenPermissions.kt).
forbidden_permissions=(
    android.permission.INTERNET
    android.permission.ACCESS_NETWORK_STATE
    android.permission.CHANGE_NETWORK_STATE
    android.permission.ACCESS_WIFI_STATE
    android.permission.CHANGE_WIFI_STATE
    android.permission.MANAGE_EXTERNAL_STORAGE
    android.permission.READ_EXTERNAL_STORAGE
    android.permission.WRITE_EXTERNAL_STORAGE
)

fail() {
    echo "::error::$*" >&2
    exit 1
}

# Newest build-tools of the SDK; on Windows the tools are aapt2.exe and apksigner.bat.
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}
[ -n "$sdk" ] || fail "ANDROID_HOME (or ANDROID_SDK_ROOT) is not set."
build_tools=$(ls -d "$sdk"/build-tools/* | sort -V | tail -n 1)
tool() {
    for candidate in "$build_tools/$1" "$build_tools/$1.exe" "$build_tools/$1.bat"; do
        if [ -f "$candidate" ]; then
            echo "$candidate"
            return
        fi
    done
    fail "$1 not found in $build_tools."
}
aapt2=$(tool aapt2)
apksigner=$(tool apksigner)

rm -rf "$out"
mkdir -p "$out/github" "$out/play"

version=""
certificate=""
bundle_code=""
for abi in "${abis[@]}"; do
    apk="$apk_dir/app-$abi-release.apk"
    [ -f "$apk" ] || fail "Missing signed APK for $abi ($apk). Are the signing settings set?"
    signers=$("$apksigner" verify --print-certs "$apk") || fail "Signature of $apk does not verify."
    digest=$(sed -n 's/.*certificate SHA-256 digest: //p' <<< "$signers" | sed -n 1p | tr -d '\r')
    [ -n "$certificate" ] || certificate=$digest
    [ "$digest" = "$certificate" ] || fail "The APKs are not signed with the same certificate."

    badging=$("$aapt2" dump badging "$apk")
    apk_version=$(echo "$badging" | sed -n "s/.*versionName='\([^']*\)'.*/\1/p" | sed -n 1p)
    version_code=$(echo "$badging" | sed -n "s/.*versionCode='\([0-9]*\)'.*/\1/p" | sed -n 1p)
    [ -n "$version" ] || version=$apk_version
    [ "$apk_version" = "$version" ] || fail "The APKs do not have the same version name."
    native=$(echo "$badging" | sed -n "s/^native-code: //p" | tr -d "'\r")
    [ "$native" = "$abi" ] || fail "$apk holds native code for '$native', expected '$abi' only."

    permissions=$("$aapt2" dump permissions "$apk")
    for permission in "${forbidden_permissions[@]}"; do
        if grep -qF "'$permission'" <<< "$permissions"; then
            fail "$apk requests the forbidden permission $permission."
        fi
    done
    echo "$abi: version $apk_version, versionCode $version_code"
    [ "$abi" != armeabi-v7a ] || bundle_code=$((version_code - 1))
    cp "$apk" "$out/github/lutrin-$version-$abi.apk"
done

if [ "$ref_type" = "tag" ] && [ "$ref_name" != "v$version" ]; then
    fail "Tag $ref_name does not match the version name $version (expected v$version)."
fi

[ -f "$bundle" ] || fail "Missing bundle ($bundle). Run ./gradlew :app:bundleRelease with the signing settings."
verification=$(jarsigner -verify "$bundle") || fail "The bundle signature does not verify."
grep -q "jar verified" <<< "$verification" || fail "The bundle is not signed."
entries=$(unzip -Z1 "$bundle")
bundle_abis=$(sed -n 's|^base/lib/\([^/]*\)/.*|\1|p' <<< "$entries" | sort -u | tr '\n' ' ')
expected_abis=$(printf '%s\n' "${abis[@]}" | sort | tr '\n' ' ')
[ "$bundle_abis" = "$expected_abis" ] || fail "The bundle has native code for '$bundle_abis', expected '$expected_abis'."
for abi in "${abis[@]}"; do
    grep -q "^base/lib/$abi/libmupdf_java\.so$" <<< "$entries" || fail "The bundle has no MuPDF library for $abi."
done
grep -q "^BUNDLE-METADATA/com.android.tools.build.profiles/baseline.prof$" <<< "$entries" ||
    fail "The bundle has no Baseline Profile (ADR 0012)."
# The bundle manifest is a protocol buffer: look for the permission names in its printable text.
manifest=$(unzip -p "$bundle" base/manifest/AndroidManifest.xml | tr -c '[:print:]' '\n')
for permission in "${forbidden_permissions[@]}"; do
    if grep -qE "${permission//./\\.}([^A-Z_]|$)" <<< "$manifest"; then
        fail "The bundle requests the forbidden permission $permission."
    fi
done
# ADR 0035: the bundle code is the armeabi-v7a code minus its rank (1), the last digit being 0.
grep -A 2 -x versionCode <<< "$manifest" | grep -qE "^$bundle_code([^0-9]|$)" ||
    fail "The bundle version code is not $bundle_code (ADR 0035)."
echo "bundle: versionCode $bundle_code"
cp "$bundle" "$out/play/lutrin-$version.aab"

(cd "$out/github" && sha256sum -- *.apk > SHA256SUMS.txt)
(cd "$out/play" && sha256sum -- *.aab > SHA256SUMS.txt)

# Body of the draft release: the CHANGELOG section of this version, then how to check the files.
notes=$(awk -v heading="## [$version]" '
    index($0, heading) == 1 { found = 1; next }
    found && /^## \[/ { exit }
    found { print }
' "$root/CHANGELOG.md")
{
    if [ -n "$notes" ]; then
        echo "$notes"
    else
        echo "Voir CHANGELOG.md."
    fi
    echo
    echo "## Vérifier les fichiers"
    echo
    echo "Choisir l'APK de l'architecture du téléphone (arm64-v8a pour presque tous les téléphones"
    echo "récents). Sommes SHA-256 : \`SHA256SUMS.txt\`. Empreinte SHA-256 du certificat de signature :"
    echo
    echo "\`$certificate\`"
} > "$out/release-notes.md"

echo "Release $version ready in $out (certificate SHA-256 $certificate)."
