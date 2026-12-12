# Third-party work

This repo's own code is MIT. It contains no third-party code; its builds download
the following, each under its own licence. If you redistribute what
`scripts/build_android.sh` or the sample app's build produces, include these.

| Work | Licence | Where |
|---|---|---|
| CrispASR v0.8.59 | MIT | https://github.com/CrispStrobe/CrispASR |
| ggml | MIT | https://github.com/ggml-org/ggml (a CrispASR submodule) |
| KleidiAI | Apache-2.0 | https://gitlab.arm.com/kleidi/kleidiai (fetched by ggml when `GGML_CPU_KLEIDIAI=ON`) |
| LLVM OpenMP runtime (`libomp.so`, from the Android NDK) | Apache-2.0 with LLVM exceptions | https://github.com/llvm/llvm-project |
| Cohere Transcribe 2.0 Nano (the model, not in this repo) | Apache-2.0 (checked on Cohere's own model card, 2026-12-12) | https://huggingface.co/CohereLabs/cohere-transcribe-2.0-nano |
| Q8_0 GGUF conversion of it, which the demo and the scripts download | Apache-2.0 | https://huggingface.co/cstr/cohere-transcribe-2.0-nano-GGUF |
| sherpa-onnx 1.13.7 Android library, with ONNX Runtime linked in (the sample's live mode) | Apache-2.0 (ONNX Runtime: MIT) | https://github.com/k2-fsa/sherpa-onnx |
| Silero VAD v5 (`silero_vad.onnx`, the sample's live mode) | MIT | https://github.com/snakers4/silero-vad, file from https://huggingface.co/csukuangfj/vad |

"Cohere" is Cohere's name for its model; this project is not made or endorsed by
Cohere.
