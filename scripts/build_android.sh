#!/usr/bin/env bash
# Builds CrispASR for Android arm64 with the int8 instructions modern phones have,
# strips it, adds OpenMP, and compiles the JNI bridge. Output: one folder to put
# beside cohere-transcribe-2-nano-q8_0.gguf on the phone.
#
# Why build it: CrispASR's published Android build targets plain ARMv8.0, so its
# libggml-cpu.so has no int8 dot product (sdot) and no int8 matrix multiply
# (smmla) - 0 of either - while Nano's weights are int8 (Q8_0). Built for
# armv8.2-a+dotprod+i8mm+fp16 with Arm's KleidiAI kernels it has 1,911, and on a
# Snapdragon 8+ Gen 1 it transcribed the same 49 s of speech in 4.1 s against
# 9.9 s, with identical text (docs/MEASUREMENTS.md).
#
# Needs: Linux or WSL, git, CMake 3.22+, Android NDK r27c (others likely work).
#
#   NDK=~/android-ndk-r27c bash scripts/build_android.sh
#
# Settings (environment):
#   NDK           the Android NDK (required)
#   OUT           output folder               default: out/arm64-v8a
#   WORK          where CrispASR is cloned    default: out/work
#   BRIDGE_CLASS  the Kotlin class the bridge registers against
#                                             default: cohere/nano/CrispBridge
#   ARCH          -march for the CPU code     default: armv8.2-a+dotprod+i8mm+fp16
#                 (a phone older than ARMv8.2 - before about 2018 - cannot run the
#                 default build; use ARCH=armv8-a for those, at about half the speed)
#   KLEIDIAI      ON or OFF                   default: ON
#   BUILD_DIR     CMake build folder name     default: build-android
set -euo pipefail

CRISP_TAG=v0.8.59
CRISP_COMMIT=c7c452ce549859b03a99a17f300c39f36d64f638
GGML_COMMIT=b2c04a757044b418009c9ec7b36485429f0b714e

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
: "${NDK:?set NDK to the Android NDK folder, e.g. NDK=~/android-ndk-r27c}"
OUT="${OUT:-$ROOT/out/arm64-v8a}"
WORK="${WORK:-$ROOT/out/work}"
BRIDGE_CLASS="${BRIDGE_CLASS:-cohere/nano/CrispBridge}"
ARCH="${ARCH:-armv8.2-a+dotprod+i8mm+fp16}"
KLEIDIAI="${KLEIDIAI:-ON}"
BUILD_DIR="${BUILD_DIR:-build-android}"
BIN="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
SRC="$WORK/CrispASR"

[ -x "$BIN/clang" ] || { echo "No NDK toolchain at $BIN"; exit 1; }
command -v cmake >/dev/null || { echo "CMake is not on PATH"; exit 1; }
mkdir -p "$WORK" "$OUT"

if [ ! -d "$SRC/.git" ]; then
  echo "==> CrispASR $CRISP_TAG"
  git clone -q --depth 1 --branch "$CRISP_TAG" https://github.com/CrispStrobe/CrispASR.git "$SRC"
fi
cd "$SRC"
[ "$(git rev-parse HEAD)" = "$CRISP_COMMIT" ] || { echo "CrispASR is not at $CRISP_COMMIT - refused"; exit 1; }
git submodule update --init --depth 1 ggml third_party/c2pa-audio >/dev/null
[ "$(git -C ggml rev-parse HEAD)" = "$GGML_COMMIT" ] || { echo "ggml is not at $GGML_COMMIT - refused"; exit 1; }

echo "==> configure: $ARCH, KleidiAI $KLEIDIAI"
cmake -S . -B "$BUILD_DIR" \
  -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-24 -DCMAKE_BUILD_TYPE=Release \
  -DBUILD_SHARED_LIBS=ON -DCRISPASR_BUILD_TESTS=OFF -DCRISPASR_BUILD_EXAMPLES=OFF \
  -DCRISPASR_BUILD_SERVER=OFF -DGGML_NATIVE=OFF -DGGML_CPU_ARM_ARCH="$ARCH" \
  -DGGML_CPU_KLEIDIAI="$KLEIDIAI" > "$WORK/configure.log" 2>&1 \
  || { tail -20 "$WORK/configure.log"; exit 1; }
echo "==> build (a few minutes)"
cmake --build "$BUILD_DIR" -j "$(nproc)" --target crispasr-lib > "$WORK/build.log" 2>&1 \
  || { tail -20 "$WORK/build.log"; exit 1; }

# Stripping takes libcrispasr.so from about 256 MB to 22 MB: the rest is debug information.
for f in src/libcrispasr.so ggml/src/libggml.so ggml/src/libggml-base.so ggml/src/libggml-cpu.so; do
  "$BIN/llvm-strip" -o "$OUT/$(basename "$f")" "$BUILD_DIR/$f"
done
OMP="$(find "$NDK/toolchains/llvm/prebuilt/linux-x86_64/lib/clang" -path '*aarch64*' -name libomp.so | head -1)"
[ -n "$OMP" ] || { echo "No aarch64 libomp.so in the NDK"; exit 1; }
"$BIN/llvm-strip" -o "$OUT/libomp.so" "$OMP"

# Refuse a CPU library without the int8 instructions it was built for.
if [ "$ARCH" != "${ARCH#*dotprod}" ]; then
  counts="$("$BIN/llvm-objdump" -d --mattr=+dotprod,+i8mm "$OUT/libggml-cpu.so" | awk '{print $3}' | grep -cE '^(sdot|smmla)$' || true)"
  [ "$counts" -gt 100 ] || { echo "libggml-cpu.so has $counts sdot/smmla - the int8 build did not take - refused"; exit 1; }
  echo "    libggml-cpu.so: $counts int8 dot/matrix instructions"
fi

echo "==> bridge for $BRIDGE_CLASS"
"$BIN/aarch64-linux-android24-clang" -O2 -shared -fPIC -Wall \
  -DCRISP_BRIDGE_CLASS="\"$BRIDGE_CLASS\"" \
  -o "$OUT/libcrisp_bridge.so" "$ROOT/bridge/crisp_bridge.c" -ldl
"$BIN/llvm-strip" "$OUT/libcrisp_bridge.so"

# The bridge must not link the engine: it loads it from the model's folder.
if "$BIN/llvm-readelf" -d "$OUT/libcrisp_bridge.so" | grep -q 'libcrispasr'; then
  echo "the bridge links libcrispasr directly - refused"; exit 1
fi
ls -la "$OUT"
