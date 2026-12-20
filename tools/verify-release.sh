#!/usr/bin/env bash
# Usage: tools/verify-release.sh v0.5.0 15 [local.apk]
set -euo pipefail
version=${1#v}
code=$2
sdk=${ANDROID_HOME:?Set ANDROID_HOME}
tools=$(find "$sdk/build-tools" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -1)
fingerprint=f5436a5fc8174bf80aaf674b01917315d0d068d67051e2d6cf6cacd2df35d28c
apk=${3:-ex-s-universal.apk}
if [[ $# == 2 ]]; then
    directory=$(mktemp -d)
    trap 'rm -f "$directory/ex-s-universal.apk" "$directory/SHA256SUMS.txt"; rmdir "$directory"' EXIT
    cd "$directory"
    base=https://github.com/jeavnex/ex-s/releases
    curl -fsSL --retry 4 "$base/latest/download/$apk" -o "$apk"
    curl -fsSL --retry 4 "$base/download/v$version/SHA256SUMS.txt" -o SHA256SUMS.txt
    grep -E '^[0-9a-f]{64}  ex-s-universal\.apk$' SHA256SUMS.txt | sha256sum -c -
fi
"$tools/apksigner" verify --print-certs "$apk" | grep -Fx "Signer #1 certificate SHA-256 digest: $fingerprint"
badging=$("$tools/aapt" dump badging "$apk")
grep -F "package: name='app.exs.client' versionCode='$code' versionName='$version'" <<< "$badging"
grep -Fx "sdkVersion:'23'" <<< "$badging"
sha256sum "$apk"
