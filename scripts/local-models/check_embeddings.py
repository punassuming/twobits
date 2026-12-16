"""Mirror of Scrybe's on-device "search by meaning": EmbeddingGemma 2 through LiteRT-LM, each
recording split into passages the way RecordingEmbeddings.passagesOf does, a recording scored by
its best passage, and matches kept by the same rule as RecordingEmbeddings.matches: a match must
beat the library's median score by MARGIN (or DEFAULT_BASELINE + MARGIN with under 4 recordings).

Usage: check_embeddings.py MODEL.litertlm [recordings.json]

recordings.json is a list of {"title", "tags", "transcript"} objects plus "queries": a list of
{"query", "expect"} where expect is the title that should come first. Without a file it uses a
small built-in set. Run it with `python -I`.
"""
import json
import sys
import time

import litert_lm
import numpy as np

PASSAGE_CHARS = 1200
OUTPUT_SIZE = 256
MARGIN = 0.08
DEFAULT_BASELINE = 0.58
MIN_FOR_MEDIAN = 4

BUILT_IN = {
    "recordings": [
        {"title": "Standup Tuesday", "tags": ["work"],
         "transcript": "Yesterday I finished the login screen. Today I'm fixing the crash on older phones. "
                       "Blocked on the design for the settings page until Maria sends the mockups."},
        {"title": "Dentist call", "tags": ["health"],
         "transcript": "The clinic said the crown is ready, so we booked the fitting for the 14th at nine. "
                       "Bring the insurance card and arrive ten minutes early."},
        {"title": "Garden plans", "tags": ["home"],
         "transcript": "We want raised beds along the fence, tomatoes and basil in the sunny corner, and "
                       "a drip line so nothing dries out when we travel in July."},
        {"title": "Car trouble", "tags": [],
         "transcript": "The engine light came on again and the mechanic thinks it's the oxygen sensor. "
                       "Quote is about three hundred dollars including labour."},
        {"title": "Book club", "tags": ["friends"],
         "transcript": "Everyone liked the ending but thought the middle dragged. Next month we read a "
                       "mystery set in Lisbon, and Sam is hosting."},
        {"title": "Quarterly budget", "tags": ["work"],
         "transcript": "Marketing spend is twelve percent over plan, mostly ads in October. We cut the "
                       "conference trip and move two contractors to next quarter."},
        {"title": "Reunión con el casero", "tags": [],
         "transcript": "El casero dice que arreglará la calefacción el lunes y que el alquiler sube un "
                       "tres por ciento en enero."},
    ],
    "queries": [
        {"query": "when is my tooth appointment", "expect": "Dentist call"},
        {"query": "vegetables in the backyard", "expect": "Garden plans"},
        {"query": "how much will the vehicle repair cost", "expect": "Car trouble"},
        {"query": "we spent too much on advertising", "expect": "Quarterly budget"},
        {"query": "what was I stuck on at work", "expect": "Standup Tuesday"},
        {"query": "landlord heating repair and rent increase", "expect": "Reunión con el casero"},
        {"query": "novel discussion with friends", "expect": "Book club"},
        {"query": "quantum physics lecture", "expect": None},
    ],
}


def passages(rec):
    """Same as RecordingEmbeddings.passagesOf: a title passage, then transcript pieces."""
    title = rec["title"] if rec["title"].strip() else "none"
    head = title + (" · " + ", ".join(rec["tags"]) if rec["tags"] else "")
    out = [f"title: {title} | text: {head}"]
    text = " ".join(rec["transcript"].split())
    start = 0
    while start < len(text):
        end = min(len(text), start + PASSAGE_CHARS)
        if end < len(text):
            cut = text.rfind(" ", start, end)
            if cut > start:
                end = cut
        piece = text[start:end].strip()
        if piece:
            out.append(f"title: {title} | text: {piece}")
        start = end
    return out


def cut_off(scores):
    """Same as RecordingEmbeddings.matches: the score a recording has to reach to count."""
    values = sorted(scores)
    if len(values) < MIN_FOR_MEDIAN:
        return DEFAULT_BASELINE + MARGIN
    mid = len(values) // 2
    median = values[mid] if len(values) % 2 else (values[mid - 1] + values[mid]) / 2
    return median + MARGIN


def main():
    model = sys.argv[1]
    data = json.load(open(sys.argv[2])) if len(sys.argv) > 2 else BUILT_IN
    t0 = time.time()
    engine = litert_lm.EmbeddingEngine(model, max_input_length=512)
    print(f"load {time.time() - t0:.1f}s")
    options = litert_lm.EmbeddingOptions(normalize=True, output_size=OUTPUT_SIZE)

    def embed(text):
        return np.array(engine.compute_embedding(text, options).embedding, dtype=np.float32)

    t0 = time.time()
    index = [(rec["title"], np.stack([embed(p) for p in passages(rec)])) for rec in data["recordings"]]
    count = sum(len(v) for _, v in index)
    print(f"indexed {count} passages in {time.time() - t0:.1f}s, {OUTPUT_SIZE} numbers each")
    hits = 0
    for q in data["queries"]:
        qv = embed(f"task: search result | query: {q['query']}")
        scores = sorted(((float(np.max(v @ qv)), title) for title, v in index), reverse=True)
        cut = cut_off([s for s, _ in scores])
        kept = [(s, t) for s, t in scores if s >= cut]
        top = kept[0][1] if kept else None
        ok = top == q["expect"]
        hits += ok
        shown = ", ".join(f"{t} {s:.2f}" for s, t in scores[:3])
        print(f"{'OK ' if ok else 'BAD'} {q['query']!r}: top={top!r} cut={cut:.2f} [{shown}]")
    print(f"{hits}/{len(data['queries'])} right")


if __name__ == "__main__":
    main()
