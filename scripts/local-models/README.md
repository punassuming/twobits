# Checking on-device models off the phone

`check_whisper.py` runs a sherpa-onnx Whisper model the way Scrybe's `WhisperEngine` does
(int8 files preferred, language `en`, 28-second windows joined with a space), so a model or a
sherpa-onnx upgrade can be checked on a computer before it reaches a device.

```bash
python3 -m venv .venv && .venv/bin/pip install "sherpa-onnx==1.13.0" numpy soundfile
curl -LO https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-whisper-tiny.tar.bz2
tar xjf sherpa-onnx-whisper-tiny.tar.bz2
.venv/bin/python scripts/local-models/check_whisper.py sherpa-onnx-whisper-tiny tiny sherpa-onnx-whisper-tiny/test_wavs/*.wav
```

Keep the pip version equal to the `sherpa-onnx-android` version in
`apps/scrybe/core/local-ai/build.gradle.kts`.

`check_vad.py` runs Scrybe's current on-device path: Silero voice detection, speech packed
into windows of at most 28 seconds (`SpeechWindows.group`), then Whisper or Parakeet on each
window. For every file it prints the old fixed-window result next to the speech-only one.

```bash
curl -LO https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx
curl -LO https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8.tar.bz2
tar xjf sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8.tar.bz2
.venv/bin/python -I scripts/local-models/check_vad.py silero_vad.onnx whisper sherpa-onnx-whisper-tiny tiny recording.wav
.venv/bin/python -I scripts/local-models/check_vad.py silero_vad.onnx parakeet sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8 recording.wav
```

`check_embeddings.py` runs Scrybe's "search by meaning" the way `SearchByMeaning` does on the phone:
EmbeddingGemma 2 Text on the CPU, 256 numbers per passage, recordings cut into passages by the
same rule as `RecordingEmbeddings.passagesOf`, and a match kept only when it beats the
library's median score by 0.08 (`RecordingEmbeddings.matches`). Without a file it runs eight
built-in searches, one of which should find nothing.

```bash
.venv/bin/pip install "litert-lm-api==0.20.1"
curl -LO https://huggingface.co/litert-community/embeddinggemma-2-text-270m-litert-lm/resolve/9be6e8b90982095dc05c2bd162e4b954ee4dbac7/embeddinggemma-2-text-270m.litertlm
.venv/bin/python -I scripts/local-models/check_embeddings.py embeddinggemma-2-text-270m.litertlm
```

`run_litertlm.py` runs a catalog `.litertlm` model the way the apps' `LiteRtLmEngine` does
(CPU backend, the apps' sampler, a fresh conversation per prompt) on Scrybe's default summary
prompt and Shelf Snap's listing prompt, which it reads from `VisionAnalysisService.kt`. Pass
photos to try a vision model. It prints one JSON line per model.

```bash
python3 -m venv .venv && .venv/bin/pip install "litert-lm-api==0.20.1"
curl -LO https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm
.venv/bin/python -I scripts/local-models/run_litertlm.py gemma-4-E2B-it.litertlm 4096 photo.jpg
```

Keep the pip version equal to `litertLm` in `gradle/libs.versions.toml`, and download the
same file revision the catalog's checksum names: Hugging Face can replace a file under `main`.

The LiteRT-LM catalog has two opt-in live tests, one that every download URL answers and one
that every catalog checksum matches the sha256 Hugging Face publishes for the file:
`TWOBITS_LIVE_CATALOG=1 ./gradlew :shared:local-models:test` (from an app directory).
Run them before a release; a checksum failure means the file under that URL has changed.
