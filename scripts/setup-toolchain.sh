#!/usr/bin/env bash
# Downloads a workspace-local JDK 17, Gradle 9.6.0 and Android SDK 36 under .toolchain/, the paths scripts/env.sh expects.
# Uses a public AndroidSDK mirror because dl.google.com is not always reachable. Linux x64 only.
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SDK="$ROOT/.toolchain/android-sdk"
DL="$ROOT/.toolchain/downloads"
MIRROR="${ANDROID_SDK_MIRROR:-https://mirrors.cloud.tencent.com/AndroidSDK}"
mkdir -p "$SDK/licenses" "$DL"

download() {
  local name="$1"
  if [ ! -s "$DL/$name" ]; then
    curl -L --fail --retry 3 -o "$DL/$name.part" "$MIRROR/$name"
    mv "$DL/$name.part" "$DL/$name"
  fi
}

TC="$ROOT/.toolchain"
if [ ! -x "$TC/jdk-17/bin/java" ]; then
  curl -L --fail --retry 3 -o "$DL/jdk-17.tar.gz" "${JDK_URL:-https://api.adoptium.net/v3/binary/latest/17/ga/linux/x64/jdk/hotspot/normal/eclipse}"
  rm -rf "$TC/jdk-17" "$TC/jdk-tmp" && mkdir -p "$TC/jdk-tmp"
  tar -xzf "$DL/jdk-17.tar.gz" -C "$TC/jdk-tmp"
  mv "$(find "$TC/jdk-tmp" -mindepth 1 -maxdepth 1 -type d | head -1)" "$TC/jdk-17"
  rm -rf "$TC/jdk-tmp"
fi
if [ ! -x "$TC/gradle-9.6.0/bin/gradle" ]; then
  curl -L --fail --retry 3 -o "$DL/gradle-9.6.0-bin.zip" "${GRADLE_URL:-https://services.gradle.org/distributions/gradle-9.6.0-bin.zip}"
  unzip -qo "$DL/gradle-9.6.0-bin.zip" -d "$TC"
fi

download "commandlinetools-linux-11076708_latest.zip"
download "platform-36_r02.zip"
download "build-tools_r36_linux.zip"
download "platform-tools_r37.0.1-linux.zip"

rm -rf "$SDK/cmdline-tools/latest"
mkdir -p "$SDK/cmdline-tools/tmp"
unzip -qo "$DL/commandlinetools-linux-11076708_latest.zip" -d "$SDK/cmdline-tools/tmp"
mv "$SDK/cmdline-tools/tmp/cmdline-tools" "$SDK/cmdline-tools/latest"
rm -rf "$SDK/cmdline-tools/tmp"

rm -rf "$SDK/platforms/android-36"
unzip -qo "$DL/platform-36_r02.zip" -d "$SDK/platforms"

rm -rf "$SDK/build-tools/36.0.0" "$SDK/build-tools/_tmp"
mkdir -p "$SDK/build-tools/_tmp"
unzip -qo "$DL/build-tools_r36_linux.zip" -d "$SDK/build-tools/_tmp"
top="$(find "$SDK/build-tools/_tmp" -mindepth 1 -maxdepth 1 -type d | head -1)"
mv "$top" "$SDK/build-tools/36.0.0"
rm -rf "$SDK/build-tools/_tmp"

rm -rf "$SDK/platform-tools"
unzip -qo "$DL/platform-tools_r37.0.1-linux.zip" -d "$SDK"

printf '24333f8a63b6825ea9c5514f83c2829b004d1dc0\n' > "$SDK/licenses/android-sdk-license"
printf '84831b9409646166d9d7f90e883e4b65d86bbf3b\n' > "$SDK/licenses/android-sdk-preview-license"

if [ -f "$ROOT/local.properties" ] && ! grep -qx "sdk.dir=$SDK" "$ROOT/local.properties"; then
  echo "local.properties already exists; left as is. Set sdk.dir=$SDK in it."
else
  echo "sdk.dir=$SDK" > "$ROOT/local.properties"
fi

echo "SDK ready at $SDK"
echo "Next (in bash): source scripts/env.sh && gradle assembleDebug"
