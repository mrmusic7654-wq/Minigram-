"""Turn words.json into work/captions.ass — grouped, word-synced subtitles.

Grouping rules (matches current short-form caption style): at most 4 words or
1.6 s per cue, breaking early on pauses > 0.55 s. One Dialogue event per cue,
so sync comes from exact event timing rather than karaoke fill tags.
"""
import os
import re

from common import (endgroup, fail, fmt_ass_time, group, load_json, log,
                    project_dir, save_json, warn)

MAX_WORDS = 4
MAX_SPAN = 1.6
PAUSE_BREAK = 0.55


def _clean(w):
    # ASS treats { } \ as control syntax — strip them from speech text.
    return re.sub(r"[{}\\]", "", w).strip()


def _chunks(words):
    chunks, cur = [], []
    for w in words:
        word = _clean(w.get("word", ""))
        if not word:
            continue
        item = {"word": word, "start": float(w["start"]), "end": float(w["end"])}
        if cur:
            gap = item["start"] - cur[-1]["end"]
            span = item["end"] - cur[0]["start"]
            if gap > PAUSE_BREAK or len(cur) >= MAX_WORDS or span > MAX_SPAN:
                chunks.append(cur)
                cur = []
        cur.append(item)
    if cur:
        chunks.append(cur)
    return chunks


def _ass_header(width, height):
    fontsize = max(48, height // 26)
    margin_v = height // 6
    return f"""[Script Info]
ScriptType: v4.00+
PlayResX: {width}
PlayResY: {height}
WrapStyle: 0
ScaledBorderAndShadow: yes

[V4+ Styles]
Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding
Style: Cap,DejaVu Sans,{fontsize},&H00FFFFFF,&H0000FFFF,&H00000000,&H96000000,1,0,0,0,100,100,0,0,1,6,0,2,60,60,{margin_v},1

[Events]
Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
"""


def run(pdir=None, project=None):
    group("captions")
    pdir = pdir or project_dir(project)
    work = os.path.join(pdir, "work")
    out = os.path.join(work, "captions.ass")
    sched = load_json(os.path.join(work, "schedule.json"))
    if sched is None:
        fail("schedule.json missing — run the schedule stage first")
    words = load_json(os.path.join(pdir, "words.json"), [])

    if not words:
        warn("no word timings — captions skipped (video will have no subtitles)")
        if os.path.isfile(out):
            os.remove(out)
        endgroup()
        return

    chunks = _chunks(words)
    if not chunks:
        warn("no speakable words after cleaning — captions skipped")
        endgroup()
        return

    width, height = sched.get("size", [1080, 1920])
    lines = [_ass_header(width, height)]
    prev_end = -1.0
    video_end = sched.get("video_duration", 1e9)
    for ch in chunks:
        start = max(ch[0]["start"], prev_end + 0.01)
        end = min(ch[-1]["end"] + 0.06, video_end)
        if end <= start:
            continue
        prev_end = end
        text = " ".join(c["word"] for c in ch)
        lines.append(f"Dialogue: 0,{fmt_ass_time(start)},{fmt_ass_time(end)},"
                     f"Cap,,0,0,0,,{text}\n")

    with open(out, "w", encoding="utf-8") as f:
        f.writelines(lines)
    n_events = sum(1 for l in lines if l.startswith("Dialogue"))
    log(f"{len(words)} words -> {n_events} caption cues -> work/captions.ass")
    endgroup()
