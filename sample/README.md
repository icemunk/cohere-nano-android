# Nano Recorder: the smallest app that uses it

One screen. The first time it fetches the model (504 MB, once); after that you tap
**Record**, talk, tap **Stop**, and the text is there, written on the phone itself.
Nothing leaves the phone.

It is four short files you can read in a few minutes and copy into your own app:

| File | What it does |
|---|---|
| [`Setup.kt`](src/main/kotlin/cohere/nano/sample/Setup.kt) | Picks the engine this phone's CPU can run (reads `/proc/cpuinfo`), copies it out of the APK beside the model, and downloads the model from Hugging Face. |
| [`Dictation.kt`](src/main/kotlin/cohere/nano/sample/Dictation.kt) | The microphone at 16 kHz, cut into stretches of up to 30 s at pauses while you talk (`Windows`), each heard by Nano on a worker thread while you go on, joined with the seam rules (`Seams`). At the stop only the last stretch is left. |
| [`MainActivity.kt`](src/main/kotlin/cohere/nano/sample/MainActivity.kt) | The screen, built in code: get the model, record and stop, the text, copy. |
| [`build.gradle.kts`](build.gradle.kts) | Plain Android SDK; the only dependency is the `nano` module of this repo. |

## Build it

1. Get the two engines: unzip `cohere-nano-engine-arm64-fast.zip` into
   `sample/engines/fast/` and `cohere-nano-engine-arm64-any.zip` into
   `sample/engines/any/` (from this repo's Releases), or build them:
   ```bash
   NDK=~/android-ndk-r27c OUT=sample/engines/fast bash scripts/build_android.sh
   NDK=~/android-ndk-r27c OUT=sample/engines/any ARCH=armv8-a KLEIDIAI=OFF BUILD_DIR=build-any bash scripts/build_android.sh
   ```
2. Build and install (JDK 17 or later, Android SDK 36):
   ```bash
   ./gradlew :sample:installDebug
   ```

Both engines go in the APK (53 MB in all) so one APK runs on every 64-bit Android
phone; the app keeps only the one it uses. To ship only one, delete the other folder
and the line in `Setup.engineFor` that would choose it.

## Measured on a OnePlus 10T, December 2026

Through the app's own path (`Dictation`), with the "fast" engine chosen by `Setup`:

| Clip | Length | Text | Heard in |
|---|---|---|---|
| JFK inaugural line | 11.0 s | word for word | 1.0 s |
| Four speakers reading it | 31.5 s, cut once at a pause | all four, word for word up to where each speaker stops | 2.4 s |

Loading Nano: 0.5 to 0.9 s.

## Test it without talking

```bash
adb push a.wav /data/local/tmp/ && adb shell run-as cohere.nano.sample cp /data/local/tmp/a.wav files/
adb shell am start -n cohere.nano.sample/.MainActivity --es wav /data/data/cohere.nano.sample/files/a.wav
adb logcat -s NanoSample
```

The file (16 kHz mono 16-bit WAV) goes through exactly the path the microphone does.
