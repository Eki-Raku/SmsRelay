#!/usr/bin/env bash
set -euo pipefail

if [[ $# != 3 ]]; then
    echo "Usage: $0 <Android SDK build-tools directory> <production baseline APK> <release candidate APK>" >&2
    exit 2
fi

tools=$1
baseline=$2
candidate=$3

package_info() {
    "$tools/aapt" dump badging "$1" | awk '/^package: / {print}'
}

signer_digests() {
    local output
    output=$("$tools/apksigner" verify --print-certs "$1")
    printf '%s\n' "$output" | awk '/^Signer #[0-9]+ certificate SHA-256 digest:/ {print $NF}' | sort
}

baseline_info=$(package_info "$baseline")
candidate_info=$(package_info "$candidate")
for info in "$baseline_info" "$candidate_info"; do
    if [[ $info != "package: name='com.raku.smsrelay' "* ]]; then
        echo "Unexpected Android application ID" >&2
        exit 1
    fi
done

baseline_version=$(sed -n "s/.*versionCode='\([0-9]*\)'.*/\1/p" <<< "$baseline_info")
candidate_version=$(sed -n "s/.*versionCode='\([0-9]*\)'.*/\1/p" <<< "$candidate_info")
if [[ -z $baseline_version || -z $candidate_version || $candidate_version -le $baseline_version ]]; then
    echo "Release candidate version code must be greater than the baseline version code" >&2
    exit 1
fi

baseline_digests=$(signer_digests "$baseline")
candidate_digests=$(signer_digests "$candidate")
if [[ -z $baseline_digests || $baseline_digests != "$candidate_digests" ]]; then
    echo "Release signing certificate does not match the production baseline" >&2
    exit 1
fi

printf '%s\n%s\nSigner certificate SHA-256:\n%s\n' "$baseline_info" "$candidate_info" "$candidate_digests"
