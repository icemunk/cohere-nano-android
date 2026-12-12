# Third-party work

This repo's own code is MIT. It contains no third-party code; its build downloads
and compiles the following, each under its own licence. If you redistribute what
`scripts/build_android.sh` produces, include these.

| Work | Licence | Where |
|---|---|---|
| CrispASR v0.8.59 | MIT | https://github.com/CrispStrobe/CrispASR |
| ggml | MIT | https://github.com/ggml-org/ggml (a CrispASR submodule) |
| KleidiAI | Apache-2.0 | https://gitlab.arm.com/kleidi/kleidiai (fetched by ggml when `GGML_CPU_KLEIDIAI=ON`) |
| LLVM OpenMP runtime (`libomp.so`, from the Android NDK) | Apache-2.0 with LLVM exceptions | https://github.com/llvm/llvm-project |
| Cohere Transcribe 2.0 Nano (the model, not in this repo) | Apache-2.0 (checked on Cohere's own model card, 2026-12-12) | https://huggingface.co/CohereLabs/cohere-transcribe-2.0-nano |
| Q8_0 GGUF conversion of it, which the demo and the scripts download | Apache-2.0 | https://huggingface.co/cstr/cohere-transcribe-2.0-nano-GGUF |

"Cohere" is Cohere's name for its model; this project is not made or endorsed by
Cohere.
