# What could make it faster

Researched December 2026. None of this is built yet; each item says what it would
take and what to measure.

## 1. Q6_K instead of Q8_0 (smallest step)

Q8_0 is near-lossless (55/58 exact transcripts in CrispASR's own check); Q4_K drops
to 31/58, too far. Q6_K sits between: about 25% smaller, and less memory to stream
per token. ggml's Q6_K kernels use `sdot` too. Measure: the same alternating
best-of-five as docs/MEASUREMENTS.md, plus the text against Q8_0 on the same clips.

## 2. The NPU: ggml's Hexagon backend

Qualcomm phones have a Hexagon NPU (HTP). ggml has an experimental Hexagon backend.
It was built for HTP v73 and later (Snapdragon 8 Gen 2 onward); initial v68/v69
support (8 Gen 1, 8+ Gen 1) came in a later change. It needs Qualcomm's Hexagon SDK
to build, and the HTP is best at int8 and fp16 matrix work, so the speed-up depends
on how much of Nano's encoder and decoder the backend takes and how much falls back
to the CPU. Measure: operator coverage first (what runs where), then speed and text.

## 3. The GPU: ggml's OpenCL backend for Adreno

ggml's OpenCL backend is tuned for Adreno 700-series GPUs and was tested on 8 Gen 1
phones, but its verified list starts at the Adreno 750, and it is fastest on Q4_0,
which costs Nano too much accuracy. Worth one test on Q8_0; not expected to beat
the int8 CPU path on these phones.

## 4. Word times through the bridge

CrispASR computes token times inside the decoder for some models. If they can be
read through the session API, `LiveTranscript` could cut at the exact moment of a
sentence end, like a transducer, instead of waiting for a pause.

## 5. Keep the session warm, and pin the threads

Opening takes 45-81 ms (the model is memory-mapped), so a session can stay open
while the app is in use. Pinning the six threads to the big cores and
the CPU governor's behaviour under sustained load are worth measuring on long
dictations, where the phone heats up.

## Phones this is for

| Phone class | Build |
|---|---|
| ARMv8.2 with dotprod and i8mm (Snapdragon 8 Gen 1+, Tensor G1+, Dimensity 9000+, Exynos 2200+) | default |
| ARMv8.2 with dotprod, no i8mm (Snapdragon 865/888) | `ARCH=armv8.2-a+dotprod+fp16` (not measured) |
| Older (ARMv8.0) | `ARCH=armv8-a` |
