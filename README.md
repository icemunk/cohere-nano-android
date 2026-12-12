# cohere-nano-android

**Cohere Transcribe 2.0 Nano, running on an Android phone's CPU, fast enough to
write as you speak.**

Nano is a 450M-parameter English speech-to-text model. There is no ONNX version,
so the usual Android route (sherpa-onnx) cannot run it. This repo runs it through
[CrispASR](https://github.com/CrispStrobe/CrispASR) (C++/ggml), built for the int8
instructions every phone from about 2018 on has, and adds what an app needs to use
it for live dictation:

| Piece | What it is |
|---|---|
| [`scripts/build_android.sh`](scripts/build_android.sh) | Builds CrispASR for arm64 with int8 dot product, int8 matrix multiply and Arm's KleidiAI kernels; strips it; adds OpenMP; compiles the bridge. About 2.4x faster than the published build, same text. |
| [`bridge/crisp_bridge.c`](bridge/crisp_bridge.c) | A 7 KB JNI bridge that loads the engine from a folder at run time, so the engine ships as a download beside the model, not in the APK. |
| [`sample/`](sample) | Nano Recorder, the smallest app that uses all of it. |
| [`nano/`](nano/src/main/kotlin/cohere/nano) | Plain Kotlin: `CrispBridge` (the bridge's Kotlin side), `Windows` (cuts a recording at pauses into stretches Nano hears best, while it records), `LiveTranscript` (words while you speak, settled in 10-20 s pieces, so the stop leaves seconds of work, not the whole dictation), `Seams` (removes the full stops Nano puts where you only paused, and the "Thank you." it invents for a breath) and `Transcribe` (the phone harness). 20 tests. |
| [`bench/`](bench) | Run and time it on a phone from a shell, no app needed. |

## Start here: speech to text on your phone

Using a coding agent? Point it at [AGENTS.md](AGENTS.md): the exact steps to a working app, how to check it, and what must hold when you put Nano in another app.

| You want | Do this |
|---|---|
| **To try it, on any phone** (Android, iPhone) or computer | Open **https://nano.rnsu.net** in the browser. It downloads the model once (504 MB, best on Wi-Fi), then transcribes what you record, on the phone itself. Nothing to install, nothing uploaded. |
| **A working app to start from** | [`sample/`](sample/): Nano Recorder, one screen, a few short files. `./gradlew :sample:installDebug`, then tap Record, talk, tap Stop, read the text. Live mode shows the words while you speak and goes back over them; stretches mode is the most accurate. The build fetches the engines; the app picks the right one for the phone and fetches the model itself. |
| **It in your Android app** | Download the engine from [Releases](https://github.com/icemunk/cohere-nano-android/releases/latest) (no build needed), the model from Hugging Face, and copy four Kotlin files: [Use it](#use-it) below. |
| **To build it yourself** | `scripts/build_android.sh` (Android) or `scripts/build_web.sh` (browser), both pinned to the same CrispASR commit. |

Which engine download:

- `cohere-nano-engine-arm64-fast.zip`: phones from about 2021 on (Snapdragon 8 Gen 1
  and later, Tensor G1 and later, Dimensity 9000 and later). Uses the int8 matrix
  instructions; the speed in the table below.
- `cohere-nano-engine-arm64-any.zip`: any 64-bit Android phone, older ones included,
  at about half the speed.

## What was tuned, and what it bought

Each change below was measured on the phone against the alternative; the numbers
are in [docs/MEASUREMENTS.md](docs/MEASUREMENTS.md).

| Change | Before | After |
|---|---|---|
| Engine built for int8 dot product, int8 matrix multiply and KleidiAI | 9.9 s for 49 s of speech | **4.1 s**, same text |
| Engine stripped and shipped beside the model, not in the APK | 254 MB | 26 MB |
| Long recordings cut at the longest pause into stretches of at most 30 s (`Windows`) | 47 words different from hearing each whole, joining the speech between pauses (14 dictations, 679 words) | **3** (measured with the batch form of the rule; `Windows` applies it while recording, judging pauses per 30 s instead of over the whole recording, and has not been re-measured on those 14) |
| Seams: no full stop where the speaker only paused, no invented "Thank you." for a breath | visible in every multi-piece dictation | gone in the test set (`SeamsTest`) |
| Cutting while recording instead of after | the whole recording heard at the stop (10.6 s wait for 44.7 s) | only the last stretch: **under 2 s** with `LiveTranscript`; with `Windows` at most one 30 s stretch, which this phone hears in about 2.5 s |
| Six threads | | fastest on a Snapdragon 8+ Gen 1; eight added nothing |

## Measured on a OnePlus 10T (Snapdragon 8+ Gen 1), December 2026

| | Published CrispASR build | This build |
|---|---|---|
| 3 dictations, 49 s of speech (best of 5) | 9.9 s | **4.1 s** |
| int8 dot/matrix instructions in `libggml-cpu.so` | 0 | 1,911 |
| Engine size | 254 MB (unstripped) | 26 MB |

In a dictation app, live:

| Dictation | Wait after the speaker stopped |
|---|---|
| 44.7 s, heard again whole at the stop | 10.6 s |
| 52.8 s, with `LiveTranscript` settling as it goes | **under 2 s** |
| Eleven everyday dictations, 0.4 to 24.6 s, current rules | 0.2 to 2.3 s |
| Parakeet TDT 0.6B v2 (sherpa-onnx), 47.7 s, for comparison | 6.5 s |

Details, method and caveats: [docs/MEASUREMENTS.md](docs/MEASUREMENTS.md).

## Use it

1. **Get the engine**: unzip one of the [release downloads](https://github.com/icemunk/cohere-nano-android/releases/latest)
   (see "Which engine download" above), or build it (Linux or WSL, Android NDK r27c, CMake):
   ```bash
   NDK=~/android-ndk-r27c bash scripts/build_android.sh
   ```
   Either way you have six libraries: `libcrispasr.so`, `libggml*.so`,
   `libomp.so`, `libcrisp_bridge.so`. The released bridge registers against
   `cohere.nano.CrispBridge`; for another class name, build it yourself.
2. **Get the model**: `cohere-transcribe-2-nano-q8_0.gguf` (504 MB) from
   [cstr/cohere-transcribe-2.0-nano-GGUF](https://huggingface.co/cstr/cohere-transcribe-2.0-nano-GGUF).
3. **Put both in one folder** your app can read, such as a download in its files
   directory.
4. **Call it from Kotlin** (copy `nano/src/main/kotlin/cohere/nano/` into your app,
   or depend on the `nano` module):
   ```kotlin
   CrispBridge.load(dir)?.let { problem -> error(problem) }
   val nano = CrispBridge.open("$dir/cohere-transcribe-2-nano-q8_0.gguf", threads = 6)
   val text = CrispBridge.transcribe(nano, samples16kMono)
   ```
5. **For live dictation**, feed `LiveTranscript` from your voice detector (Silero
   VAD through sherpa-onnx works well): `closed(...)` for each stretch of speech
   followed by a pause, `talking(...)` for what is being said now, `step()` every
   3 s, `finish()` at the stop.

If your class is not `cohere.nano.CrispBridge`, build with
`BRIDGE_CLASS=your/package/CrispBridge`.

**Try it on a phone without an app:**
`bash bench/run_on_phone.sh model.gguf a.wav` prints load time, per-file time and
text, then the first file again as a live dictation with the time the stop took.

## Try it in a browser

Live: **https://nano.rnsu.net** (also https://cohere-nano.pages.dev). [web/](web/) is a one-page demo: it downloads the model from Hugging Face once
(kept in the browser's file storage after that), then transcribes a recording or a
file on the visitor's own device. Nothing is uploaded.

```bash
bash scripts/build_web.sh          # CrispASR's WebAssembly build into web/engine/ (needs Emscripten)
python scripts/serve_web.py        # http://localhost:8000, with the headers that give it threads
```

Measured on a 32-core PC in Chromium, December 2026: the 11 s JFK sample in 5.8-6.2 s
(about 1.9x real time) with 8 threads, word for word. Not yet measured on a phone browser.
To publish: `npx wrangler pages deploy web --project-name cohere-nano --branch main`
(Cloudflare Pages project `cohere-nano`); `web/_headers` sets the cross-origin
isolation the threads need.

## How it works

[docs/HOW_IT_WORKS.md](docs/HOW_IT_WORKS.md): why the engine is a download, the load
order, threads, and how live dictation works with a model that gives no word times.

## What is next

[docs/RESEARCH.md](docs/RESEARCH.md): the NPU (Hexagon) and GPU (OpenCL) routes,
smaller quantisations, and what each would take.

## Requirements

- An arm64 phone with ARMv8.2 dot product and i8mm (Snapdragon 8 Gen 1 and later,
  Tensor G1 and later, Dimensity 9000 and later). Older phones: build with
  `ARCH=armv8-a`, at about half the speed.
- Android 7.0 (API 24) or later.
- About 1 GB of free RAM while it runs (the model is memory-mapped).

## Licences

This repo: MIT ([LICENSE](LICENSE)). It downloads and builds other people's work,
each under its own licence: [NOTICE.md](NOTICE.md).
