#!/usr/bin/env bash
# Run from the repository root after testing the unsigned build. The password is read by apksigner.
set -euo pipefail
umask 077
keys=${1:?Supply the signing directory outside the repository}
unsigned=app/build/outputs/apk/release/app-release-unsigned.apk
version=$(sed -n "s/^[[:space:]]*versionName '\([0-9.]*\)'/\1/p" app/build.gradle)
test -n "$version"
name="Lines-I-Keep-$version.apk"
mkdir -p app/build/distributions
destination="app/build/distributions/$name"
if [[ -e "$destination" ]]; then
    echo "Move the existing signed build before signing another candidate." >&2
    exit 1
fi
python3 tools/check_lint.py
candidate=$(mktemp -d app/build/distributions/candidate.XXXXXXXX)
apksigner sign --v1-signing-enabled false --v2-signing-enabled true \
    --v3-signing-enabled true --v4-signing-enabled false \
    --ks "$keys/release.p12" --ks-key-alias release --ks-pass stdin \
    --out "$candidate/$name" "$unsigned"
(cd "$candidate" && shasum -a 256 "$name" > "$name.sha256")
python3 tools/verify_release.py "$candidate/$name" --tag "v$version"
mv "$candidate/$name" "$candidate/$name.sha256" app/build/distributions/
rmdir "$candidate"
