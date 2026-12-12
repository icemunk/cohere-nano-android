# Publishing

## GitHub (private first)

```bash
gh repo create cohere-nano-android --private --source . --push
```

Review it there, then make it public from the repo's Settings when ready. Nothing in
it is private: no recordings, no transcripts, no keys, no addresses. Check again
before going public with:

```bash
git grep -nIiE "token|secret|password|api[_-]?key|@[a-z0-9-]+\.(com|net|org)" -- . ':!docs/PUBLISHING.md'
```

## Prebuilt engine (GitHub Releases)

Most app developers will not want to build CrispASR. Attach the six libraries from
`out/arm64-v8a/` to a release as one zip, with its SHA-256 in the release notes, and
the build's pins (CrispASR and ggml commits, ARCH, KleidiAI) so anyone can rebuild
it and compare.

## Hugging Face (optional)

The model already lives at
[cstr/cohere-transcribe-2.0-nano-GGUF](https://huggingface.co/cstr/cohere-transcribe-2.0-nano-GGUF);
do not re-upload it. What Hugging Face adds is reach: people searching for
on-device speech-to-text find model repos, not GitHub. A small model repo with:

- a model card (below) linking the GGUF, this repo and the release,
- the prebuilt engine zip (or a link to the GitHub release),

and the tag `android`, `on-device`, `automatic-speech-recognition`, `gguf`.

Draft card:

```markdown
---
license: mit
tags: [automatic-speech-recognition, android, on-device, gguf, crispasr]
base_model: cstr/cohere-transcribe-2.0-nano-GGUF
---
# Cohere Transcribe 2.0 Nano for Android

An Android runtime for Cohere Transcribe 2.0 Nano (Q8_0 GGUF): CrispASR built for
ARMv8.2 int8 (dot product, i8mm, KleidiAI), a JNI bridge that loads it from a
download, and Kotlin for live dictation. 12x real time on a Snapdragon 8+ Gen 1,
2.4x faster than the stock build with identical text.

Code, build and measurements: <GitHub link>.
```
