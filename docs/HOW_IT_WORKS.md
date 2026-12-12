# How it works

## The engine is a download, not part of the APK

The model is 504 MB and the engine 26 MB. Put in an APK, every install would carry
them, used or not. Here the app ships only the three Kotlin files; the model's folder
holds the engine too:

```
files/speech/cohere-nano-en/
  cohere-transcribe-2-nano-q8_0.gguf   504 MB
  libcrispasr.so                        22 MB
  libggml-cpu.so  libggml-base.so  libggml.so  libomp.so
  libcrisp_bridge.so                     7 KB
```

`CrispBridge.load(dir)` loads `libcrisp_bridge.so` with `System.load`. The bridge's
`JNI_OnLoad` registers its four natives against `CrispBridge`, and `nativeLoad`
`dlopen`s the engine in dependency order, each with `RTLD_GLOBAL` so the next finds
the ones before it by soname:

```
libomp.so -> libggml-base.so -> libggml-cpu.so -> libggml.so -> libcrispasr.so
```

The bridge then looks up the six calls it uses (`crispasr_session_open`,
`_transcribe_lang`, `_result_n_segments`, `_result_segment_text`, `_result_free`,
`_close`). Nothing is linked at build time, so a missing library or call comes back
as a sentence the app can show, never a crash at load.

Android allows `System.load` from an app's own files directory. Libraries loaded
this way must be in a folder the app owns, not on external storage.

## The build

`scripts/build_android.sh` pins CrispASR v0.8.59 and its ggml to exact commits and
refuses anything else, so a build is repeatable. It configures with:

| Setting | Why |
|---|---|
| `GGML_CPU_ARM_ARCH=armv8.2-a+dotprod+i8mm+fp16` | `sdot` (int8 dot product) and `smmla` (int8 matrix multiply), the instructions that do Q8_0 work in one step |
| `GGML_CPU_KLEIDIAI=ON` | Arm's hand-tuned matrix kernels; 5.0 to 4.1 s on top of the above |
| `GGML_NATIVE=OFF` | build for the phone, not for the build machine |
| `BUILD_SHARED_LIBS=ON` | the bridge loads the libraries by path |

It then strips the libraries (debug information was 230 MB of the 254), copies the
NDK's OpenMP runtime, and refuses a CPU library with fewer than 100 `sdot`/`smmla`
instructions, so a build that silently fell back to ARMv8.0 never ships.

## Threads

Six. On the Snapdragon 8+ Gen 1 the fastest four cores do the work and two of the
slow ones help; eight threads were no faster (docs/MEASUREMENTS.md).

## Live dictation with a model that gives no word times

A streaming transducer (Parakeet, Zipformer) says when each word was spoken, so an
app can cut the text at a sentence end at the exact moment, settle what came before
it, and only ever re-hear the rest.

Nano, through CrispASR's session API, returns text without times. So `LiveTranscript`
settles by stretches of speech instead:

1. The voice detector closes a stretch when a pause follows it. Closed stretches wait
   in `pending`.
2. Every 3 s, `step()` hears the pending stretches together. They are settled -
   written for good, never heard again - once they add up to 10 s and the text ends a
   sentence, or 20 s whatever it ends with. Nano ends every hearing with a full stop,
   so "ends a sentence" alone says nothing about a short stretch: settling at every
   pause gave fragments ("Because. Well"), and Nano punctuates far better with 10 s
   or more of context.
3. What is being said right now is heard too, but only shown, never settled.
4. At the stop, `finish()` hears only what is left: the unsettled stretches and the
   last few seconds.

So the wait at the stop no longer grows with the dictation: 10.6 s became under 2 s
on a 52.8 s dictation, and 0.2-2.3 s across eleven everyday ones.

## Silence

Like Whisper, Nano answers a breath, a cough or a bump with a stock phrase from its
training data, most often "Thank you." A real voice detector (Silero VAD) keeps most
silence away, but a breath can pass as speech. `Seams.isSilencePhrase` drops a hearing
whose whole text is one of those phrases ("Thank you", "Thanks", "Bye", "Yeah",
"Okay"...) on under 1.5 s of audio. The same words inside real speech are never
touched, and a dictation that is nothing but "Okay." is kept.

## Seams

Nano punctuates every clip as a complete utterance: each settled piece ends with a
full stop and the next begins with a capital. `Seams.join` repairs each join from
its words, since pause length cannot tell the difference (docs/MEASUREMENTS.md):

- the piece before ends in "..." (Nano's way of writing a pause mid-thought), or
- the piece after starts in lower case, or
- the piece before ends on a word a sentence does not end on (*that, and, the, to,
  my, is, although*...), or
- the piece after starts with a word that carries a sentence on (*on, through, or,
  and, which*...)

then the full stop (or "...") goes and the capital is lowered, except for "I", words
with a capital inside them ("YouTube"), and capitalised pairs ("New York"). A question
mark or an exclamation stays.

What it does not catch: a seam with no tell-tale word on either side ("the parcel.
Tomorrow") keeps its full stop.
