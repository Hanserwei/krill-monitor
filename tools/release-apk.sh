#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")/.."
tag="${1:?Usage: tools/release-apk.sh v0.2.3}"
version=$(sed -n 's/^[[:space:]]*versionName = "\([0-9][0-9.]*\)"$/\1/p' app/build.gradle.kts)
if [[ ! "$tag" =~ ^v[0-9]+\.[0-9]+\.[0-9]+$ || "$tag" != "v$version" ]]; then
  echo "Release tag must match app/build.gradle.kts versionName: v$version" >&2
  exit 1
fi
: "${ANDROID_KEYSTORE_PATH:?Set ANDROID_KEYSTORE_PATH to the release PKCS12 keystore}"
: "${ANDROID_KEYSTORE_PASSWORD:?Set ANDROID_KEYSTORE_PASSWORD}"
if [[ ! -f "$ANDROID_KEYSTORE_PATH" ]]; then
  echo "Release keystore does not exist" >&2
  exit 1
fi

sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [[ -z "$sdk" && -f local.properties ]]; then
  sdk=$(sed -n 's/^sdk.dir=//p' local.properties)
fi
tools_version=$(sed -n 's/^[[:space:]]*buildToolsVersion = "\([0-9.]*\)"$/\1/p' app/build.gradle.kts)
build_tools="${sdk:-$HOME/Android/Sdk}/build-tools/$tools_version"
for tool in zipalign apksigner aapt; do
  if [[ ! -x "$build_tools/$tool" ]]; then
    echo "Missing Android build tool: $build_tools/$tool" >&2
    exit 1
  fi
done

env -u ANDROID_KEYSTORE_PASSWORD -u ANDROID_KEYSTORE_BASE64 -u ANDROID_KEYSTORE_PATH ./gradlew assembleRelease
unsigned="app/build/outputs/apk/release/app-release-unsigned.apk"
if [[ ! -f "$unsigned" ]]; then
  echo "Release APK was not produced at $unsigned" >&2
  exit 1
fi
dist="${KRILL_DIST_DIR:-dist}"
mkdir -p "$dist"
scratch=$(mktemp -d)
trap 'rm -rf "$scratch"' EXIT
apk="krill-monitor-$version.apk"
"$build_tools/zipalign" -P 16 -f 4 "$unsigned" "$scratch/aligned.apk"
"$build_tools/apksigner" sign \
  --ks "$ANDROID_KEYSTORE_PATH" \
  --ks-key-alias krill-monitor \
  --ks-pass env:ANDROID_KEYSTORE_PASSWORD \
  --out "$scratch/$apk" "$scratch/aligned.apk"
"$build_tools/apksigner" verify --verbose --print-certs "$scratch/$apk" > "$scratch/ANDROID-SIGNING-CERT.txt"
"$build_tools/zipalign" -c -P 16 4 "$scratch/$apk"
badging=$("$build_tools/aapt" dump badging "$scratch/$apk")
grep -Fq "package: name='com.hanserwei.krill_monitor' versionCode='" <<< "$badging"
grep -Fq "versionName='$version'" <<< "$badging"
grep -Fxq "sdkVersion:'34'" <<< "$badging"
grep -Fxq "targetSdkVersion:'37'" <<< "$badging"
if grep -q '^application-debuggable' <<< "$badging"; then
  echo "Refusing to publish a debuggable APK" >&2
  exit 1
fi
check_license() {
  unzip -p "$scratch/$apk" "assets/licenses/$1" > "$scratch/$1"
  test -s "$scratch/$1"
  cmp "$2" "$scratch/$1"
}
check_license MIT-LICENSE.txt LICENSE
check_license Apache-2.0.txt LICENSES/Apache-2.0.txt
check_license ThirdPartyNotices.md THIRD_PARTY_NOTICES.md
mv "$scratch/$apk" "$dist/$apk"
mv "$scratch/ANDROID-SIGNING-CERT.txt" "$dist/ANDROID-SIGNING-CERT.txt"
(cd "$dist" && sha256sum "$apk" > SHA256SUMS)
printf 'Signed release: %s/%s\n' "$dist" "$apk"
