# Measurements

All on one phone: OnePlus 10T, Snapdragon 8+ Gen 1 (1x Cortex-X2, 3x A710, 4x A510),
16 GB RAM, Android 15, December 2026. Model: `cohere-transcribe-2-nano-q8_0.gguf`.
CrispASR v0.8.59.

## Engine builds

Three English dictations, 25, 19 and 4.6 s (49 s in all), run from an adb shell
with `bench/nanobench.c`, six threads. Builds alternated, best of five each:

| Build | Time | Speed |
|---|---|---|
| Published `crispasr-android-arm64-v8a` (ARMv8.0) | 9.9 s | 5x real time |
| Built for `armv8.2-a+dotprod+i8mm+fp16`, KleidiAI off | 5.0 s | 10x |
| The same with KleidiAI on (this repo's default) | **4.1 s** | **12x** |

All three gave the same text on these clips, and the int8 build gave the same text
as the published one on a wider set of 20 dictations (248 s, 0.9 to 33 s each).

Why: `llvm-objdump` finds 0 `sdot` and 0 `smmla` instructions in the published
`libggml-cpu.so`, so int8 matrix work runs on widening multiplies. The
ARMv8.2 build has 1,911.

**How noisy this is:** over adb, on a phone in use, the same build took 22.8 s and
48.8 s for the 20 clips in two runs (screen on, on battery, CPU at 54-63 C), and a
shell gets the cores Android spares. Only alternating runs and a best-of-several
compare fairly. Timings from inside a real app are the ones that count.

## Threads

Same three clips (25, 19 and 4.6 s), published build:

| Threads | Times |
|---|---|
| 2 | 6.6 / 5.9 / 1.7 s |
| 4 | 12.2 / 4.8 / 1.3 s (first run, cold) |
| 6 | 4.2 / 2.8 / 0.8 s |
| 8 | 3.9 / 2.9 / 0.8 s |

Six is the setting; eight adds nothing (the four A510 cores are slow, and the
seventh and eighth threads wait on them).

## Load

45-81 ms to open the model: it is memory-mapped, not read.

## Live dictation, in an app

Measured in a dictation app's own records (time from the speaker stopping to the
final text), with Silero VAD in front:

| Dictation | Model, approach | Wait after stop |
|---|---|---|
| 44.7 s, one long run | Nano, open stretch heard again whole | 10.6 s |
| 52.8 s | Nano, settling at every pause (first version) | **1.3 s** |
| 47.7 s | Parakeet TDT 0.6B v2, sherpa-onnx, word-time cuts | 6.5 s |
| 36.6 s | Parakeet, the same | 2.5 s |

Settling at every pause was fast but cut sentences and let breaths through as
"Thank you." The current rules (settle at 10 s that ends a sentence or at 20 s, drop
stock phrases on under 1.5 s) were replayed on the phone over eleven everyday
dictations of 0.4 to 24.6 s with `bench/run_on_phone.sh`, which prints each file
heard whole beside the live result:

| | Result |
|---|---|
| "Thank you." from silence | 0 (the same dictations had 2 in an app on the first version) |
| Sentences cut at a pause | 0 (had at least 5) |
| Wait after the stop | 0.2 to 2.3 s |
| Text against hearing the whole file at once | the same in 3; a word or a comma apart in 7; a 0.4 s "Yeah." lost, because the harness's simple energy detector ignores sounds under 0.2 s (an app's real detector does not) |

## Accuracy

There is no reference text for these dictations, so this is a reading, not a word
error rate. On the 20 dictations (not published: they are one person's own speech),
Nano was right where Parakeet TDT 0.6B v2 was wrong in at least five - a phrase misheard
as a different phrase, a word cut short, a number written out - and both failed a
0.9 s clip. Nano keeps fillers ("uh"), which an
app may want to remove.

Quantisation, from CrispASR's own check of exact transcripts: Q8_0 55/58, Q4_K 31/58.
Q8_0 is what this repo uses.

## Seams

Pause length does not separate a sentence end from a pause mid-sentence: in five
dictations, faster-whisper word times put mid-sentence pauses at 2.6, 3.2 and 5.9 s
against about 1.1 s at the one clear sentence end. That is why `Seams` judges each
seam by its words, not by the pause.

## Live: pauses and re-hearing

14 real dictations (1.7 to 64 s, 679 words in all), replayed on the same phone
through `bench/run_on_phone.sh`. Each live result is compared word for word with
Nano hearing the whole recording at once - not with a human transcript, so this
measures what live transcription loses against the model's own best reading.

| Live setup | Words different from whole | Stop (after the speaker stops) |
|---|---|---|
| Speech only, pauses cut out, joined with 0.1 s gaps | 47 | 0.2 - 1.3 s |
| The recording as it was, pauses kept (`RAW=1`) | 19 | 0.5 - 1.4 s, once 3.4 s |
| Pauses kept + settled pieces re-heard in stretches up to 30 s while talking (default) | 14 | as above: nothing extra at the stop |
| As above + the unrevised pieces re-heard at the stop (`reviseAtStop`) | 9 | up to 5.5 s |
| For reference: the recording cut into stretches of up to 30 s at its longest pauses (`WINDOWS`) | 3 | - |

Two causes, in order of size: Nano reads speech stitched together without its
pauses worse, even in a 3 s clip with no seam at all; and a word at the edge of a
piece is guessed without what came next. The default keeps the pauses and re-hears
while the speaker talks, so the stop costs no more than before.

