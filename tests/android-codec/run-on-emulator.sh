#!/usr/bin/env bash
set -euo pipefail

# This probe runs the production format preparation against Android's real
# MediaExtractor and MediaCodec, without installing the arm64-only APK on the
# x86_64 CI emulator. All pushed audio/video is synthetic.
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [[ -z "$SDK" ]]; then
  echo "ANDROID_HOME or ANDROID_SDK_ROOT is required" >&2
  exit 1
fi
ANDROID_JAR="$SDK/platforms/android-35/android.jar"
D8="$(find "$SDK/build-tools" -type f -name d8 | sort -V | tail -n 1)"
if [[ ! -f "$ANDROID_JAR" || -z "$D8" ]]; then
  echo "Android API 35 and build-tools are required" >&2
  exit 1
fi

TMP="$(mktemp -d)"
REMOTE="/data/local/tmp/rechka-codec-regression"
cleanup() {
  adb shell rm -rf "$REMOTE" >/dev/null 2>&1 || true
  rm -rf "$TMP"
}
trap cleanup EXIT
mkdir -p "$TMP/classes" "$TMP/dex"

javac --release 8 -cp "$ANDROID_JAR" -d "$TMP/classes" \
  "$ROOT/app/src/main/java/ru/dm1sh/rechka/transcriber/AudioCodecFormat.java" \
  "$ROOT/tests/android-codec/AudioCodecRegression.java"
jar cf "$TMP/classes.jar" -C "$TMP/classes" .
"$D8" --release --min-api 33 --lib "$ANDROID_JAR" --output "$TMP/dex" "$TMP/classes.jar"

adb shell mkdir -p "$REMOTE"
adb push -q "$TMP/dex/classes.dex" "$REMOTE/classes.dex"
for fixture in "$ROOT"/tests/android-codec/fixtures/*; do
  adb push -q "$fixture" "$REMOTE/$(basename "$fixture")"
done
adb shell "CLASSPATH=$REMOTE/classes.dex app_process / ru.dm1sh.rechka.transcriber.AudioCodecRegression $REMOTE"
