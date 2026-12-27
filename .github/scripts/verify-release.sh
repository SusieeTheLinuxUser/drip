#!/usr/bin/env bash
set -euo pipefail

fail() { echo "Release verification failed: $*" >&2; exit 1; }

apk=${1:?Pass the release APK path}
version=${2:?Pass the version name}
[[ -s $apk ]] || fail "missing APK at $apk"
tools=$(find "$ANDROID_HOME/build-tools" -name apksigner | sort -V | tail -1) || fail "cannot locate Android build tools"
[[ -x $tools ]] || fail "apksigner is missing"
certs=$("$tools" verify --print-certs "$apk") || fail "invalid APK signature"
expected=e86b337682a665635dc0a057e999dd3400cb79b2ac85dc4786469511804537db

# Build Tools 36 prints "Signer #1", 37 prints "V2 Signer:".
found=false
while IFS= read -r line; do
  [[ $line == *"certificate SHA-256 digest:"* ]] || continue
  [[ $line =~ ^(Signer\ #[0-9]+|V[0-9.]+\ Signer:)\ certificate\ SHA-256\ digest:\ ([[:xdigit:]]{64})$ ]] ||
    fail "unrecognized signing certificate format"
  [[ ${BASH_REMATCH[2],,} == "$expected" ]] || fail "unexpected signing certificate"
  found=true
done <<< "$certs"
[[ $found == true ]] || fail "no signing certificate SHA-256 digest found"

info=$("$(dirname "$tools")/aapt" dump badging "$apk") || fail "cannot read APK manifest"
grep -Fq "package: name='io.github.susieethelinuxuser.drip'" <<< "$info" || fail "wrong application ID"
grep -Fq "versionName='$version'" <<< "$info" || fail "version does not match $version"
if grep -Fq android.permission.INTERNET <<< "$info"; then fail "INTERNET permission present"; fi
if grep -Fq application-debuggable <<< "$info"; then fail "APK is debuggable"; fi
code=$(sed -n "s/^package: .*versionCode='\([0-9]*\)'.*/\1/p" <<< "$info")
[[ $code =~ ^[0-9]+$ ]] || fail "missing version code"
notes="fastlane/metadata/android/en-US/changelogs/$code.txt"
[[ -s $notes ]] || fail "missing release notes at $notes"
cp "$notes" notes.txt
