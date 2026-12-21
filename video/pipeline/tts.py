"""Generate the voiceover from script.md with edge-tts (free, no API key).

Only runs when the project has no user-provided voiceover file. Word-boundary
events from edge-tts become words.json directly — no whisper needed for TTS
audio. Output: voiceover.tts.mp3 + words.json in the project folder.
"""
import asyncio
import os
import re

from common import (endgroup, fail, find_voiceover, group, load_json, log,
                    project_dir, save_json, warn)

DEFAULT_VOICE = "en-US-AriaNeural"


def plain_text(markdown):
    t = re.sub(r"```.*?```", " ", markdown, flags=re.S)
    t = re.sub(r"\[([^\]]*)\]\([^)]*\)", r"\1", t)      # links -> text
    t = re.sub(r"^[#>\-\*\+]+\s*", "", t, flags=re.M)  # headings/bullets
    t = re.sub(r"[*`_~]", "", t)                        # emphasis
    t = re.sub(r"https?://\S+", " ", t)
    t = re.sub(r"[ \t]+", " ", t)
    t = re.sub(r"\n{2,}", "\n", t)
    return t.strip()


async def _synthesize(text, voice, out_mp3):
    import edge_tts
    words = []
    # edge-tts >= 7.4 defaults to SentenceBoundary — word timings must be
    # requested explicitly (older versions don't take the kwarg at all).
    try:
        com = edge_tts.Communicate(text, voice, boundary="WordBoundary")
    except TypeError:
        com = edge_tts.Communicate(text, voice)
    with open(out_mp3, "wb") as f:
        async for chunk in com.stream():
            if chunk.get("type") == "audio":
                f.write(chunk["data"])
            elif chunk.get("type") == "WordBoundary":
                start = chunk["offset"] / 1e7          # 100ns ticks -> seconds
                dur = chunk.get("duration", 0) / 1e7
                w = (chunk.get("text") or "").strip()
                if w:
                    words.append({"word": w, "start": round(start, 3),
                                  "end": round(start + dur, 3)})
    return words


def run(pdir=None, project=None):
    group("tts (voiceover)")
    pdir = pdir or project_dir(project)

    existing = find_voiceover(pdir)
    words_path = os.path.join(pdir, "words.json")
    if existing and not existing.lower().startswith("voiceover.tts."):
        log(f"using provided voiceover: {os.path.basename(existing)} — skipping TTS")
        endgroup()
        return existing
    if existing and load_json(words_path, []):
        log(f"reusing generated {os.path.basename(existing)}")
        endgroup()
        return existing
    # Audio without usable timings (or nothing): (re)synthesize so
    # words.json gets real word boundaries (edge-tts >= 7.4 needs
    # boundary="WordBoundary" — see _synthesize).

    script_path = os.path.join(pdir, "script.md")
    if not os.path.isfile(script_path):
        fail("script.md missing — nothing to voice")
    with open(script_path, encoding="utf-8") as f:
        text = plain_text(f.read())
    if not text:
        fail("script.md has no speakable text")

    plan = load_json(os.path.join(pdir, "plan.json")) or {}
    voice = plan.get("voice") or os.environ.get("TTS_VOICE") or DEFAULT_VOICE
    out_mp3 = os.path.join(pdir, "voiceover.tts.mp3")
    log(f"synthesizing {len(text)} chars with edge-tts voice={voice}")

    try:
        words = asyncio.run(_synthesize(text, voice, out_mp3))
    except Exception as e:  # edge-tts needs network; surface a clean error
        fail(f"edge-tts failed: {e.__class__.__name__}: {e}")

    if not os.path.isfile(out_mp3) or os.path.getsize(out_mp3) < 1000:
        fail("edge-tts produced no audio (empty output)")
    if not words:
        warn("edge-tts returned no word timings — captions will be skipped")
    save_json(os.path.join(pdir, "words.json"), words)
    log(f"wrote {os.path.basename(out_mp3)} ({os.path.getsize(out_mp3)} bytes), "
        f"{len(words)} word timings")
    endgroup()
    return out_mp3
