"""Mirror of Scrybe's WhisperEngine (sherpa-onnx offline Whisper, int8 preferred, language en,
28-second windows joined with a space). Usage: whisper_like_app.py MODEL_DIR PREFIX WAV..."""
import sys, time, os
import numpy as np, soundfile as sf, sherpa_onnx

model_dir, prefix, wavs = sys.argv[1], sys.argv[2], sys.argv[3:]
def pick(base):
    for ext in (".int8.onnx", ".onnx"):
        p = os.path.join(model_dir, base + ext)
        if os.path.exists(p): return p
    raise SystemExit("missing " + base)
t0 = time.time()
rec = sherpa_onnx.OfflineRecognizer.from_whisper(
    encoder=pick(f"{prefix}-encoder"), decoder=pick(f"{prefix}-decoder"),
    tokens=os.path.join(model_dir, f"{prefix}-tokens.txt"), language="en", task="transcribe", num_threads=2)
print(f"load {time.time()-t0:.1f}s")
CHUNK = 28
for w in wavs:
    s, sr = sf.read(w, dtype="float32", always_2d=True); s = s[:, 0]
    size = CHUNK * sr; parts = []; t0 = time.time()
    for off in range(0, len(s), size):
        st = rec.create_stream(); st.accept_waveform(sr, s[off:off+size]); rec.decode_stream(st)
        txt = st.result.text.strip()
        if txt: parts.append(txt)
    print(f"{os.path.basename(w)} sr={sr} dur={len(s)/sr:.1f}s windows={-(-len(s)//size)} t={time.time()-t0:.1f}s :: {' '.join(parts)}")
