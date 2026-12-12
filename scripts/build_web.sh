#!/usr/bin/env bash
# Builds CrispASR's own WebAssembly package (bindings/javascript) into web/engine/,
# for the browser demo in web/. Needs Emscripten on PATH (source emsdk_env.sh).
#
#   bash scripts/build_web.sh
#   cd web && python3 -m http.server 8000   # then open http://localhost:8000
#
# Env: WORK (where CrispASR is cloned, default out/work), BUILD_DIR.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
CRISP_TAG=v0.8.59
CRISP_COMMIT=c7c452ce549859b03a99a17f300c39f36d64f638
WORK="${WORK:-$ROOT/out/work}"
BUILD_DIR="${BUILD_DIR:-$WORK/build-web}"
SRC="$WORK/CrispASR"
command -v emcmake >/dev/null || { echo "Emscripten is not on PATH: source /path/to/emsdk/emsdk_env.sh"; exit 1; }

mkdir -p "$WORK"
if [ ! -d "$SRC/.git" ]; then
  echo "==> CrispASR $CRISP_TAG"
  git clone -q --depth 1 --branch "$CRISP_TAG" https://github.com/CrispStrobe/CrispASR.git "$SRC"
fi
cd "$SRC"
[ "$(git rev-parse HEAD)" = "$CRISP_COMMIT" ] || { echo "CrispASR is not at $CRISP_COMMIT - refused"; exit 1; }
git submodule update --init --depth 1 ggml third_party/c2pa-audio >/dev/null

# "-include stdlib.h": parts of CrispASR call setenv/posix_memalign without it,
# which newer Emscripten (7.x) headers no longer pull in on their own.
# EXPORTED_RUNTIME_METHODS: the binding copies audio in through Module.HEAPU8,
# which Emscripten 7 no longer exports unless asked.
# THREAD_POOL: the engine runs in a Web Worker that blocks while it computes, so a
# thread not started in advance never starts and it hangs. The audio front end
# (core/mel.cpp) takes one thread per core while the model's compute holds up to 7
# (worker.js asks for at most 8), so the pool is the device's core count + 8.
# Measured on a 32-core PC: 38 threads at once.
echo "==> configure (WebAssembly, SIMD, threads)"
emcmake cmake -S . -B "$BUILD_DIR" -DCMAKE_BUILD_TYPE=Release \
  -DCRISPASR_WASM=ON -DCRISPASR_WASM_SINGLE_FILE=OFF \
  -DCMAKE_C_FLAGS="-include stdlib.h" -DCMAKE_CXX_FLAGS="-include stdlib.h" \
  -DCMAKE_EXE_LINKER_FLAGS="-sEXPORTED_RUNTIME_METHODS=HEAPU8,FS_createDataFile" \
  -DCRISPASR_WASM_THREAD_POOL=navigator.hardwareConcurrency+8 \
  -DCRISPASR_BUILD_TESTS=OFF -DCRISPASR_BUILD_EXAMPLES=OFF -DCRISPASR_BUILD_SERVER=OFF \
  > "$WORK/configure-web.log" 2>&1 || { tail -20 "$WORK/configure-web.log"; exit 1; }
echo "==> build (several minutes)"
cmake --build "$BUILD_DIR" -j "$(nproc)" --target libwhisper > "$WORK/build-web.log" 2>&1 \
  || { tail -20 "$WORK/build-web.log"; exit 1; }

mkdir -p "$ROOT/web/engine"
cp "$BUILD_DIR"/bin/libwhisper.js "$BUILD_DIR"/bin/libwhisper.wasm "$ROOT/web/engine/"
ls -la "$ROOT/web/engine"
