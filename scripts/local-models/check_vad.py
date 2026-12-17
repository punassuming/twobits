"""Mirror of Scrybe's on-device speech path: Silero voice detection (sherpa-onnx), speech grouped
into windows of at most 28 seconds, then each window decoded with Whisper or Parakeet.

Usage:
  check_vad.py VAD_MODEL whisper MODEL_DIR PREFIX WAV...
  check_vad.py VAD_MODEL parakeet MODEL_DIR WAV...

For each WAV it prints the fixed 28-second result (what Scrybe did before) and the
voice-detection result, so the two can be compared. Run it with `python -I`.
"""
import os
import sys
import time

import numpy as np
import sherpa_onnx
import soundfile as sf

VAD_RATE = 16000
MAX_WINDOW_SECONDS = 28
PAD_SECONDS = 0.25


def resample_linear(samples, from_rate, to_rate):
    """Same as SpeechWindows.resampleLinear in Kotlin."""
    if from_rate == to_rate:
        return samples
    out_len = int(len(samples) * to_rate // from_rate)
    pos = np.arange(out_len) * (from_rate / to_rate)
    return np.interp(pos, np.arange(len(samples)), samples).astype(np.float32)


def speech_spans(vad_model, samples, rate):
    """(start, end) sample spans at `rate`, end exclusive. Same settings as SileroSpeechDetector."""
    audio = resample_linear(samples, rate, VAD_RATE)
    config = sherpa_onnx.VadModelConfig()
    config.silero_vad.model = vad_model
    config.silero_vad.threshold = 0.5
    config.silero_vad.min_silence_duration = 0.5
    config.silero_vad.min_speech_duration = 0.25
    config.silero_vad.max_speech_duration = 27
    config.silero_vad.window_size = 512
    config.sample_rate = VAD_RATE
    config.num_threads = 1
    vad = sherpa_onnx.VoiceActivityDetector(config, buffer_size_in_seconds=60)
    spans = []

    def drain():
        while not vad.empty():
            seg = vad.front
            spans.append((seg.start, seg.start + len(seg.samples)))
            vad.pop()

    window = 512
    for off in range(0, len(audio), window):
        vad.accept_waveform(audio[off:off + window])
        drain()
    vad.flush()
    drain()
    scale = rate / VAD_RATE
    return [(int(round(s * scale)), min(len(samples), int(round(e * scale)))) for s, e in spans]


def group_windows(spans, total, rate):
    """Same as SpeechWindows.group in Kotlin: pad, merge, split, then pack into windows."""
    max_len = MAX_WINDOW_SECONDS * rate
    pad = int(PAD_SECONDS * rate)
    padded = sorted((max(0, s - pad), min(total, e + pad)) for s, e in spans if e > s)
    merged = []
    for s, e in padded:
        if merged and s <= merged[-1][1]:
            merged[-1] = (merged[-1][0], max(merged[-1][1], e))
        else:
            merged.append((s, e))
    pieces = []
    for s, e in merged:
        while e - s > max_len:
            pieces.append((s, s + max_len))
            s += max_len
        pieces.append((s, e))
    windows, current, length = [], [], 0
    for s, e in pieces:
        if current and length + (e - s) > max_len:
            windows.append(current)
            current, length = [], 0
        current.append((s, e))
        length += e - s
    if current:
        windows.append(current)
    return windows


def decode(rec, rate, audio):
    st = rec.create_stream()
    st.accept_waveform(rate, audio)
    rec.decode_stream(st)
    return st.result.text.strip()


def main():
    vad_model, kind = sys.argv[1], sys.argv[2]
    if kind == "whisper":
        model_dir, prefix, wavs = sys.argv[3], sys.argv[4], sys.argv[5:]

        def pick(base):
            for ext in (".int8.onnx", ".onnx"):
                p = os.path.join(model_dir, base + ext)
                if os.path.exists(p):
                    return p
            raise SystemExit("missing " + base)

        rec = sherpa_onnx.OfflineRecognizer.from_whisper(
            encoder=pick(f"{prefix}-encoder"), decoder=pick(f"{prefix}-decoder"),
            tokens=os.path.join(model_dir, f"{prefix}-tokens.txt"), language="en",
            task="transcribe", num_threads=2)
    elif kind == "parakeet":
        model_dir, wavs = sys.argv[3], sys.argv[4:]
        rec = sherpa_onnx.OfflineRecognizer.from_transducer(
            encoder=os.path.join(model_dir, "encoder.int8.onnx"),
            decoder=os.path.join(model_dir, "decoder.int8.onnx"),
            joiner=os.path.join(model_dir, "joiner.int8.onnx"),
            tokens=os.path.join(model_dir, "tokens.txt"),
            model_type="nemo_transducer", num_threads=2)
    else:
        raise SystemExit("kind must be whisper or parakeet")

    for w in wavs:
        s, rate = sf.read(w, dtype="float32", always_2d=True)
        s = s[:, 0]
        name = os.path.basename(w)
        size = MAX_WINDOW_SECONDS * rate
        t0 = time.time()
        fixed = [decode(rec, rate, s[o:o + size]) for o in range(0, len(s), size)]
        t_fixed = time.time() - t0
        t0 = time.time()
        spans = speech_spans(vad_model, s, rate)
        windows = group_windows(spans, len(s), rate)
        vad_text = [decode(rec, rate, np.concatenate([s[a:b] for a, b in win])) for win in windows]
        t_vad = time.time() - t0
        speech = sum(b - a for a, b in spans) / rate
        print(f"== {name} rate={rate} length={len(s) / rate:.1f}s speech={speech:.1f}s")
        print(f"  fixed  windows={len(fixed)} t={t_fixed:.1f}s :: {' '.join(t for t in fixed if t)}")
        print(f"  voice  windows={len(windows)} t={t_vad:.1f}s :: {' '.join(t for t in vad_text if t)}")


if __name__ == "__main__":
    main()
