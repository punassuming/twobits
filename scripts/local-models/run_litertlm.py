#!/usr/bin/env python3
"""Run a catalog .litertlm model off the phone, the way the TwoBits apps call it.

Uses LiteRT-LM's Python package on the CPU with the apps' sampler (top-k 10, top-p 0.95,
temperature 0.8), a fresh conversation per prompt and the apps' own prompts:

- Scrybe's default summary profile on a short meeting transcript
- Shelf Snap's listing prompt (read from VisionAnalysisService.kt) on a text-only item
- the same prompt with each photo given, for vision models

Prints one JSON line with load time, per-prompt time, whether the listing came back as JSON,
the reply text and the process's peak memory. Keep the pip version equal to the litertlm-android
version in gradle/libs.versions.toml.

    python3 -m venv .venv && .venv/bin/pip install "litert-lm-api==0.20.1"
    .venv/bin/python -I scripts/local-models/run_litertlm.py MODEL.litertlm 4096 [photo.jpg ...]
"""
import importlib.metadata
import json
import pathlib
import re
import resource
import sys
import tempfile
import time

import litert_lm as lm

REPO = pathlib.Path(__file__).resolve().parents[2]
VISION_SOURCE = REPO / "apps/shelf-snap/app/src/main/java/com/shelfsnap/app/data/remote/VisionAnalysisService.kt"

SUMMARY_SYSTEM = "You are a helpful assistant. Summarize the transcript below concisely. Return only the summary."
TRANSCRIPT = (
    "Thanks everyone for joining the Thursday planning call. First item is the spring market booth. Dana "
    "confirmed we have the corner spot, booth fourteen, and setup starts at seven a.m. on Saturday the twelfth. "
    "Marcus can do the morning shift and Priya offered to take the afternoon if someone pairs with her. "
    "Second, the budget. We spent about four hundred and twenty dollars on printing last month, over the three "
    "hundred we planned. We agreed to ask both print shops for a sample run, and Priya will collect quotes by "
    "next Wednesday. Third, photos for the newsletter are now due the Monday before it goes out. Last, the "
    "volunteer thank-you dinner moves from the twentieth to the twenty-seventh, and Dana will update the invite."
)
LISTING_USER = "Please analyse the item in the following photo(s) and return the JSON."
TEXT_ITEM = (
    "The item: a red plastic toy robot about 20 cm tall, with a blue face screen, big cartoon eyes, "
    "headphone-style ears and an antenna, standing behind a small grey podium. No brand visible. "
    "Light scuffs on the feet. Return the JSON."
)


def listing_system_prompt() -> str:
    source = VISION_SOURCE.read_text()
    match = re.search(r'internal val SYSTEM_PROMPT =\s*"""\n(.*?)"""\.trimIndent\(\)', source, re.S)
    if not match:
        sys.exit(f"SYSTEM_PROMPT not found in {VISION_SOURCE}")
    lines = match.group(1).splitlines()
    indent = min(len(line) - len(line.lstrip()) for line in lines if line.strip())
    return "\n".join(line[indent:] for line in lines).strip()


def reply_text(response) -> str:
    content = response.get("content")
    if isinstance(content, list):
        return "".join(part.get("text", "") for part in content if isinstance(part, dict))
    return str(content)


def is_listing_json(text: str) -> bool:
    match = re.search(r"\{.*\}", text, re.S)
    if not match:
        return False
    try:
        listing = json.loads(match.group(0))
    except ValueError:
        return False
    return all(key in listing for key in ("category", "title", "condition"))


def main() -> None:
    model_path, max_tokens, photos = sys.argv[1], int(sys.argv[2]), sys.argv[3:]
    sampler = lm.SamplerConfig(top_k=10, top_p=0.95, temperature=0.8, seed=7)
    result = {"model": pathlib.Path(model_path).name, "runtime": importlib.metadata.version("litert-lm-api")}
    extra = {"vision_backend": lm.Backend.CPU()} if photos else {}
    started = time.time()
    engine = lm.Engine(
        model_path,
        backend=lm.Backend.CPU(thread_count=4),
        max_num_tokens=max_tokens,
        cache_dir=tempfile.mkdtemp(prefix="litertlm-cache-"),
        **extra,
    )
    result["load_s"] = round(time.time() - started, 1)

    def run(name, system, message):
        conversation = engine.create_conversation(
            system_message=system,
            sampler_config=sampler,
            # Matches LiteRtLmEngine: the apps turn thinking off.
            thinking_config=lm.ThinkingConfig(enable_thinking=False),
        )
        began = time.time()
        try:
            text = reply_text(conversation.send_message(message))
            result[name] = {"s": round(time.time() - began, 1), "json": is_listing_json(text), "text": text}
        except Exception as error:  # noqa: BLE001 - report the failure and carry on with the next prompt
            result[name] = {"error": repr(error)}

    listing_system = listing_system_prompt()
    run("summary", SUMMARY_SYSTEM, f"Transcript:\n{TRANSCRIPT}\n\nOutput only the result.")
    run("listing_text", listing_system, TEXT_ITEM)
    for photo in photos:
        contents = lm.Contents.of(lm.Content.ImageFile(str(pathlib.Path(photo).resolve())), lm.Content.Text(LISTING_USER))
        run(f"listing_photo:{pathlib.Path(photo).name}", listing_system, lm.Message.user(contents))
    result["peak_rss_mb"] = round(resource.getrusage(resource.RUSAGE_SELF).ru_maxrss / 1024)
    print(json.dumps(result))


if __name__ == "__main__":
    main()
