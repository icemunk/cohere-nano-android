# Bench

Two ways to run Nano on a phone from a shell, without an app.

## `run_on_phone.sh`: through the bridge and the Kotlin side

```bash
bash bench/run_on_phone.sh cohere-transcribe-2-nano-q8_0.gguf a.wav b.wav
```

Compiles `nano/`, converts it to dex, pushes it with the engine and the clips to
`/data/local/tmp/cohere-nano`, and runs `cohere.nano.Transcribe` with
`app_process`. Prints the load time, then per file: seconds of audio, milliseconds
taken, text. Then the first file again as a live dictation (`LiveTranscript` in 3 s
steps) and the time its stop took. This is the end-to-end check that a build works.

## `nanobench.c`: the C API alone

For comparing engine builds without the JVM in the way. Build with the NDK against
the engine's libraries:

```bash
$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android24-clang -O2 \
  -o nanobench bench/nanobench.c -Lout/arm64-v8a -lcrispasr
adb push nanobench out/arm64-v8a/*.so /data/local/tmp/nb/
adb shell "cd /data/local/tmp/nb && LD_LIBRARY_PATH=. ./nanobench model.gguf 6 a.wav b.wav"
```

## Measuring fairly

A phone in use is noisy: the same build has taken 22.8 s and 48.8 s for the same
clips. Alternate the builds you compare, run each five times, take the best, and
note the temperature (`adb shell cat /sys/class/thermal/thermal_zone*/temp`).

Remove everything after: `adb shell rm -rf /data/local/tmp/cohere-nano /data/local/tmp/nb`.
