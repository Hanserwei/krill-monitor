#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
version=$(sed -n 's/^[[:space:]]*versionName = "\([0-9][0-9.]*\)"$/\1/p' app/build.gradle.kts)
[[ -n "$version" ]]

check_rejection() {
  local tag=$1 expected=$2 output
  shift 2
  if output=$(env -i PATH="$PATH" HOME="$HOME" ANDROID_HOME=/nonexistent-sdk "$@" bash tools/release-apk.sh "$tag" 2>&1); then
    echo "Unexpected release success" >&2
    exit 1
  fi
  [[ "$output" == *"$expected"* && "$output" != *synthetic-secret-never-print* ]]
}

for tag in v999.0.0 main "v$version-unreviewed"; do
  check_rejection "$tag" 'Release tag must match'
done
check_rejection "v$version" ANDROID_KEYSTORE_PATH
check_rejection "v$version" 'Release keystore does not exist' \
  ANDROID_KEYSTORE_PATH=/nonexistent-release-key.p12 ANDROID_KEYSTORE_PASSWORD=synthetic-secret-never-print

files=app/src/main/assets/licenses
cmp LICENSE "$files/MIT-LICENSE.txt"
cmp LICENSES/Apache-2.0.txt "$files/Apache-2.0.txt"
cmp THIRD_PARTY_NOTICES.md "$files/ThirdPartyNotices.md"

# Exercise the real alignment, signing and APK checks without touching release keys or dist/.
scratch=$(mktemp -d)
trap 'rm -rf "$scratch"' EXIT
export ANDROID_KEYSTORE_PATH="$scratch/test.p12"
export ANDROID_KEYSTORE_PASSWORD=synthetic-secret-never-print
export KRILL_DIST_DIR="$scratch/dist"
keytool -genkeypair -storetype PKCS12 -keystore "$ANDROID_KEYSTORE_PATH" \
  -storepass:env ANDROID_KEYSTORE_PASSWORD -alias krill-monitor -keyalg RSA \
  -keysize 2048 -validity 1 -dname "CN=Krill Test" -noprompt
bash tools/release-apk.sh "v$version"
test -s "$KRILL_DIST_DIR/krill-monitor-$version.apk"
grep -Fq 'CN=Krill Test' "$KRILL_DIST_DIR/ANDROID-SIGNING-CERT.txt"
(cd "$KRILL_DIST_DIR" && sha256sum -c SHA256SUMS)
echo "Release checks passed"
