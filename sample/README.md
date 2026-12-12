# Nano Recorder: the smallest app that uses it

One screen. The first time it fetches the model (504 MB, once); after that you tap
**Record**, talk, tap **Stop**, and the text is there, written on the phone itself.
Nothing leaves the phone.

Two modes, chosen with the button above **Record** (it remembers):

- **⚡ Live words** (the default): the words appear while you speak, and Nano goes
  back over them as you go - the words still being said are replaced at each
  hearing, settled pieces are heard again together so a word at an edge is
  corrected by the words after it. Done a second or two after you stop.
- **🎯 Stretches**: the text appears at each pause, up to 30 s at a time. The most
  accurate (3 words in 679 differed from hearing each recording whole).

It is a few short files you can read in a few minutes and copy into your own app:

| File | What it does |
|---|---|
| [`Setup.kt`](src/main/kotlin/cohere/nano/sample/Setup.kt) | Picks the engine this phone's CPU can run (reads `/proc/cpuinfo`), copies it out of the APK beside the model, and downloads the model from Hugging Face. |
| [`LiveDictation.kt`](src/main/kotlin/cohere/nano/sample/LiveDictation.kt) | Live words: the Silero voice detector (through sherpa-onnx) closes a stretch at every half-second pause; at each pause, and every 3 s of talk without one, Nano hears what is not settled yet (`LiveTranscript`). At the stop, hearings not started are skipped. |
| [`Dictation.kt`](src/main/kotlin/cohere/nano/sample/Dictation.kt) | Stretches: the microphone at 16 kHz, cut into stretches of up to 30 s at pauses while you talk (`Windows`), each heard by Nano on a worker thread while you go on, joined with the seam rules (`Seams`). At the stop only the last stretch is left. |
| [`MainActivity.kt`](src/main/kotlin/cohere/nano/sample/MainActivity.kt) | The screen, built in code: get the model, the mode, record and stop, the text, copy. |
| [`build.gradle.kts`](build.gradle.kts) | Plain Android SDK plus sherpa-onnx (for the voice detector), both fetched and checked by the build. |

## Build it

JDK 17 or later and the Android SDK (platform 36):

```bash
./gradlew :sample:installDebug
```

The first build fetches the two engines from this repo's release v1.0, the
sherpa-onnx library (38 MB) and the Silero model (1.8 MB), and checks each one's
SHA-256 sum. To use your own builds instead, put them in `sample/engines/fast/`
and `sample/engines/any/` first:

```bash
NDK=~/android-ndk-r27c OUT=sample/engines/fast bash scripts/build_android.sh
NDK=~/android-ndk-r27c OUT=sample/engines/any ARCH=armv8-a KLEIDIAI=OFF BUILD_DIR=build-any bash scripts/build_android.sh
```

Both engines go in the APK so one APK runs on every 64-bit Android phone; the app
keeps only the one it uses. The APK is 79 MB: 53 MB of engines, 24 MB of the
detector library. Without live mode: delete `LiveDictation.kt`, the
`sherpaAar` dependency and the mode button, and it is 53 MB. To ship only one, delete the other folder
and the line in `Setup.engineFor` that would choose it.

## Measured on a OnePlus 10T, December 2026

Through the app's own path, with the "fast" engine chosen by `Setup`. Live mode
feeds a file at the pace of speech, as a microphone would:

| Clip | Length | Mode | Text | Ready after the stop |
|---|---|---|---|---|
| JFK inaugural line | 11.0 s | Stretches | word for word | 1.0 s |
| JFK inaugural line | 11.0 s | Live words (5 hearings while it played) | word for word | 1.9 s |
| Four speakers reading it | 31.5 s | Stretches (cut once at a pause) | all four, word for word up to where each speaker stops | 2.4 s |
| Four speakers reading it | 31.5 s | Live words (18 hearings) | the same words, one seam without a full stop | 3.3 s |

Not yet measured here: a real voice through the microphone. The live settings
(detector, 10-20 s settling, 30 s rechecking) are the ones measured with live
dictation on real recordings; see docs/MEASUREMENTS.md.

Loading Nano: 0.5 to 0.9 s.

## Test it without talking

```bash
adb push a.wav /data/local/tmp/ && adb shell run-as cohere.nano.sample cp /data/local/tmp/a.wav files/
adb shell am start -n cohere.nano.sample/.MainActivity --es wav /data/data/cohere.nano.sample/files/a.wav
adb logcat -s NanoSample
```

The file (16 kHz mono 16-bit WAV) goes through exactly the path the microphone does.
Add `--es mode live` or `--es mode stretches` to pick the mode.
