# For coding agents: a working speech-to-text app from this repo

The goal most people bring here: an Android app where you tap Record, talk, tap Stop,
and read what you said, transcribed on the phone by Cohere Transcribe 2.0 Nano.
`sample/` is that app. Build it first; it is also the reference for adding Nano to
another app.

## 1. Build and run the sample (about 5 minutes)

Needs: JDK 17 or later, the Android SDK with platform 36 (`ANDROID_HOME`, or
`sdk.dir` in `local.properties`), and a 64-bit Android phone (Android 8.0+) on adb.

```bash
./gradlew :nano:test             # 20 tests, no phone needed
./gradlew :sample:installDebug   # the first build fetches both engines (21 MB, SHA-256 checked)
```

Open **Nano Recorder** on the phone, tap **Get the model** (504 MB from Hugging Face,
once), then **Record**. The button above it switches between live words (the default)
and stretches (the most accurate). Nothing else to set up: the app picks the engine the phone's
CPU can run and keeps the model in its own files.

## 2. Check it works, without talking to it

```bash
adb shell am start -n cohere.nano.sample/.MainActivity --ez download true   # fresh install: fetch the model
adb logcat -s NanoSample                                                    # "model downloaded", then "loaded: engine fast|any"
curl -L -o jfk.wav https://raw.githubusercontent.com/CrispStrobe/CrispASR/v0.8.59/samples/jfk.wav
adb push jfk.wav /data/local/tmp/ && adb shell run-as cohere.nano.sample cp /data/local/tmp/jfk.wav files/
adb shell am start -S -n cohere.nano.sample/.MainActivity --es wav /data/data/cohere.nano.sample/files/jfk.wav
# add --es mode live or --es mode stretches to pick the mode
adb logcat -d -s NanoSample   # text: And so, my fellow Americans, ask not what your country can do for you, ask what you can do for your country.
```

A test file goes through exactly the path the microphone does (16 kHz mono 16-bit WAV).

## 3. Put it in another app

Copy what the sample does; each piece is short.

| Step | Where in the sample | Must hold |
|---|---|---|
| Engine | `Setup.engineFor`, `Setup.installEngine` | The "fast" engine stops the app with SIGILL on a CPU without `asimddp`, `i8mm` and `asimdhp`; use "any" there. The six `.so` files go in **one folder with the model**: the bridge loads the engine from that folder. |
| Model | `Setup.downloadModel` | `cohere-transcribe-2-nano-q8_0.gguf`, 504,498,240 bytes. |
| Kotlin | `nano/src/main/kotlin/cohere/nano/` | Keep the package `cohere.nano`: the released bridge registers its natives against `cohere.nano.CrispBridge`. Another package means building the bridge yourself (`BRIDGE_CLASS=your/pkg/CrispBridge scripts/build_android.sh`). With minify on, keep that class: `-keep class cohere.nano.CrispBridge { native <methods>; }`. |
| Load | `MainActivity.openNano` | `CrispBridge.load(folder)` once per process, then `CrispBridge.open(modelPath, threads = 6)` off the main thread. |
| Audio | `Dictation.start` | 16 kHz mono floats in -1..1 (`AudioRecord`, `VOICE_RECOGNITION`, PCM 16-bit / 32768). Needs `RECORD_AUDIO`. |
| Accuracy | `Dictation.feed`, `hear` | Feed `Windows` and hear each stretch it hands out: Nano is most accurate on stretches of at most 30 s cut at a pause. Drop `Seams.isSilencePhrase` results, join with `Seams.join`. Never send Nano a whole long recording in one call. |
| Threads | `Dictation` | One session, one thread: every `transcribe` call on the same worker. |

Words while the speaker is still talking: copy `LiveDictation.kt`, the sample's live
mode. It puts the Silero voice detector (sherpa-onnx, fetched by the sample's build)
in front of `LiveTranscript`; keep its settings (threshold 0.35, 0.5 s of silence,
a hearing at each pause and every 3 s of talk, closed speech handed over with its
pauses in). docs/HOW_IT_WORKS.md says why each one is what it is.

## What the numbers are

Measured on a OnePlus 10T (Snapdragon 8+ Gen 1); see docs/MEASUREMENTS.md. Other
phones: expect the fast engine on Snapdragon 8 Gen 1 / Tensor G1 / Dimensity 9000
and later, about half the speed with the "any" engine on older ones.
