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

The LiteRT-LM catalog has an opt-in reachability test:
`TWOBITS_LIVE_CATALOG=1 ./gradlew :shared:local-models:test` (from an app directory).
