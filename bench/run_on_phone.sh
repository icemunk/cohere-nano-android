#!/usr/bin/env bash
# Transcribes WAV files on a connected phone through the bridge and the Kotlin
# side, from a shell - no app needed. Proves the build works end to end and times it.
#
#   bash bench/run_on_phone.sh MODEL.gguf a.wav [b.wav ...]
#
# Needs: adb with one phone connected (USB or wireless debugging), the engine
# folder from scripts/build_android.sh (OUT, default out/arm64-v8a), the Android
# SDK's d8 (ANDROID_HOME or ANDROID_SDK_ROOT), and JAVA_HOME for Gradle.
# WAV files: 16 kHz, mono, 16-bit PCM (ffmpeg -i in.m4a -ar 16000 -ac 1 out.wav).
# Everything goes to /data/local/tmp/cohere-nano on the phone; remove it after
# with: adb shell rm -rf /data/local/tmp/cohere-nano
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="${OUT:-$ROOT/out/arm64-v8a}"
THREADS="${THREADS:-6}"
MODEL="${1:?usage: run_on_phone.sh MODEL.gguf a.wav [b.wav ...]}"; shift
[ $# -gt 0 ] || { echo "give at least one WAV file"; exit 2; }
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:?set ANDROID_HOME}}"
D8="$(ls -d "$SDK"/build-tools/*/ | sort -V | tail -1)d8"
[ -e "$D8" ] || D8="$D8.bat"
DEV=/data/local/tmp/cohere-nano
# Git Bash on Windows rewrites /data/... arguments into Windows paths; stop that,
# and hand Windows tools (d8, adb) Windows paths for files on this machine.
export MSYS_NO_PATHCONV=1
host() { if command -v cygpath >/dev/null; then cygpath -m "$1"; else printf '%s' "$1"; fi; }

echo "==> compile and dex"
(cd "$ROOT" && ./gradlew -q :nano:jar)
STDLIB="$(find "${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2" -name 'kotlin-stdlib-2.0.21.jar' | head -1)"
mkdir -p "$ROOT/out/dex"
"$D8" --release --min-api 24 --output "$(host "$ROOT/out/dex")" "$(host "$ROOT/nano/build/libs/nano.jar")" "$(host "$STDLIB")"

echo "==> push"
adb shell mkdir -p $DEV/engine $DEV/clips
adb push "$(host "$ROOT/out/dex/classes.dex")" $DEV/nano.dex >/dev/null
for f in "$OUT"/*.so; do adb push "$(host "$f")" $DEV/engine/ >/dev/null; done
adb shell "[ -f $DEV/model.gguf ] && [ \$(stat -c %s $DEV/model.gguf) = $(stat -c %s "$MODEL") ]" \
  || adb push "$(host "$MODEL")" $DEV/model.gguf
clips=""
for w in "$@"; do adb push "$(host "$w")" $DEV/clips/ >/dev/null; clips="$clips $DEV/clips/$(basename "$w")"; done

echo "==> run ($THREADS threads)"
adb shell "cd $DEV && RAW=${RAW:-1} REVISE=${REVISE:-1} STOPREV=${STOPREV:-0} LD_LIBRARY_PATH=$DEV/engine CLASSPATH=$DEV/nano.dex app_process / cohere.nano.Transcribe $DEV/engine $DEV/model.gguf $THREADS $clips" 2>&1 \
  | grep -vE '^(repack|kleidiai):' 
