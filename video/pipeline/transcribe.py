"""Word-level timings for a user-provided voiceover via faster-whisper.

Skipped automatically when words.json already exists (edge-tts writes it) or
when there is no voiceover yet. Output: words.json in the project folder.
"""
import os

from common import (endgroup, fail, find_voiceover, group, load_json, log,
                    project_dir, save_json, warn)


def run(pdir=None, project=None):
    group("transcribe")
    pdir = pdir or project_dir(project)
    words_path = os.path.join(pdir, "words.json")

    if os.path.isfile(words_path):
        n = len(load_json(words_path, []))
        log(f"words.json already exists ({n} words) — skipping transcription")
        endgroup()
        return

    audio = find_voiceover(pdir)
    if not audio:
        warn("no voiceover found — nothing to transcribe")
        endgroup()
        return
    if os.path.basename(audio).lower().startswith("voiceover.tts."):
        warn("TTS audio without word timings — captions will be skipped "
             "(delete voiceover.tts.* to regenerate with timings)")
        endgroup()
        return

    plan = load_json(os.path.join(pdir, "plan.json")) or {}
    model_name = os.environ.get("WHISPER_MODEL", "small")
    try:
        from faster_whisper import WhisperModel
    except ImportError:
        fail("faster-whisper is not installed — "
             "pip install -r video/pipeline/requirements.txt")

    log(f"loading whisper model '{model_name}' (downloaded once, then cached)")
    model = WhisperModel(model_name, device="cpu", compute_type="int8")
    language = plan.get("language") or None
    segments, info = model.transcribe(
        audio, word_timestamps=True, vad_filter=True, language=language)

    words = []
    for seg in segments:
        for w in (seg.words or []):
            t = (w.word or "").strip()
            if t:
                words.append({"word": t, "start": round(float(w.start), 3),
                              "end": round(float(w.end), 3)})
    if not words:
        warn("whisper heard no speech — captions will be skipped")
    save_json(words_path, words)
    log(f"{len(words)} words transcribed "
        f"(language={info.language}, p={info.language_probability:.2f})")
    endgroup()
