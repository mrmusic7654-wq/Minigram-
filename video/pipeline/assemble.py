"""Concatenate segments, burn captions, mux the voiceover -> out/final.mp4.

  work/segments/*.mp4  --concat-->  (+ ass captions if present)
  + voiceover          --mux------>  out/final.mp4

Also writes out/report.md (beat table, license manifest, word count) so the
uploaded artifact is self-describing.
"""
import glob
import os
import shutil
import subprocess

from common import (endgroup, fail, find_voiceover, group, load_json, log,
                    project_dir, save_json, step_summary, warn, ffprobe_duration)


def _ffmpeg():
    exe = shutil.which("ffmpeg")
    if exe:
        return exe
    try:
        import imageio_ffmpeg
        return imageio_ffmpeg.get_ffmpeg_exe()
    except ImportError:
        fail("ffmpeg not found — install it or pip install imageio-ffmpeg")


def _has_filter(ffmpeg, name):
    try:
        out = subprocess.run([ffmpeg, "-hide_banner", "-filters"],
                             capture_output=True, text=True, timeout=30)
        return name in out.stdout
    except Exception:
        return False


def _write_report(pdir, out_dir, sched, words, licenses, video_dur, audio_dur):
    lines = ["# Video report", ""]
    lines.append(f"- generated: by the video-edit workflow")
    lines.append(f"- size: {sched['size'][0]}x{sched['size'][1]} @ {sched['fps']} fps")
    lines.append(f"- video: {video_dur:.2f}s · audio: {audio_dur:.2f}s · "
                 f"words: {len(words)}")
    lines.append("")
    lines.append("| # | beat | kind | start | end | source |")
    lines.append("|---|---|---|---|---|---|")
    lic_by_beat = {l.get("beat"): l for l in licenses}
    for i, b in enumerate(sched["beats"]):
        if b["kind"] == "broll" and b["id"] in lic_by_beat:
            l = lic_by_beat[b["id"]]
            src = f"[{l.get('source')}]({l.get('page_url')}) ({l.get('license')})"
        elif b["kind"] == "broll":
            src = "_placeholder_"
        else:
            src = "stick-figure (rendered)"
        lines.append(f"| {i} | {b['id']} | {b['kind']} | {b['start']:.2f} | "
                     f"{b['end']:.2f} | {src} |")
    if licenses:
        lines += ["", "## Asset licenses", ""]
        for l in licenses:
            lines.append(f"- **{l.get('beat')}** — {l.get('license')} · "
                         f"{l.get('author') or 'unknown'} · {l.get('page_url')}")
    lines += ["", "## Words", ""]
    if words:
        lines.append(" ".join(w["word"] for w in words))
    else:
        lines.append("_no word timings_")
    with open(os.path.join(out_dir, "report.md"), "w", encoding="utf-8") as f:
        f.write("\n".join(lines) + "\n")


def run(pdir=None, project=None):
    group("assemble")
    pdir = pdir or project_dir(project)
    work = os.path.join(pdir, "work")
    out_dir = os.path.join(pdir, "out")
    os.makedirs(out_dir, exist_ok=True)

    sched = load_json(os.path.join(work, "schedule.json"))
    if sched is None:
        fail("schedule.json missing — run the schedule stage first")
    segments = sorted(glob.glob(os.path.join(work, "segments", "*.mp4")))
    expected = len(sched["beats"])
    if len(segments) != expected:
        fail(f"expected {expected} segments, found {len(segments)} — "
             "run the render stage first")
    audio = find_voiceover(pdir)
    if not audio:
        fail("no voiceover — run the tts stage first")

    ffmpeg = _ffmpeg()
    audio_dur = ffprobe_duration(audio)

    # 1) concat all segments (identical encode params -> stream copy)
    concat_list = os.path.join(work, "concat.txt")
    with open(concat_list, "w", encoding="utf-8") as f:
        for seg in segments:
            f.write(f"file '{os.path.abspath(seg)}'\n")
    joined = os.path.join(work, "joined.mp4")
    log(f"concat {len(segments)} segments -> work/joined.mp4")
    ret = subprocess.run(
        [ffmpeg, "-y", "-hide_banner", "-loglevel", "error",
         "-f", "concat", "-safe", "0", "-i", concat_list,
         "-c", "copy", joined]).returncode
    if ret != 0 or not os.path.isfile(joined):
        # Fallback: re-encode through the concat filter (handles oddities).
        log("stream-copy concat failed — re-encoding via concat filter")
        cmd = [ffmpeg, "-y", "-hide_banner", "-loglevel", "error"]
        for seg in segments:
            cmd += ["-i", seg]
        n = len(segments)
        fc = "".join(f"[{i}:v]" for i in range(n)) + \
            f"concat=n={n}:v=1:a=0[v]"
        cmd += ["-filter_complex", fc, "-map", "[v]",
                "-c:v", "libx264", "-preset", "medium", "-crf", "18",
                "-pix_fmt", "yuv420p", joined]
        if subprocess.run(cmd).returncode != 0:
            fail("concat failed for all strategies")

    # 2) burn captions + mux audio
    final = os.path.join(out_dir, "final.mp4")
    ass = os.path.join(work, "captions.ass")
    use_ass = os.path.isfile(ass) and _has_filter(ffmpeg, "ass")
    if os.path.isfile(ass) and not use_ass:
        warn("ffmpeg lacks the 'ass' filter — captions not burned "
             "(captions.ass is still in the artifact)")

    cmd = [ffmpeg, "-y", "-hide_banner", "-loglevel", "error",
           "-i", joined, "-i", audio]
    if use_ass:
        # ass= wants a path; escape colons/backslashes minimally.
        ass_escaped = ass.replace("\\", "\\\\").replace(":", "\\:")
        cmd += ["-vf", f"ass='{ass_escaped}'"]
    cmd += ["-map", "0:v", "-map", "1:a",
            "-c:v", "libx264", "-preset", "medium", "-crf", "18",
            "-pix_fmt", "yuv420p",
            "-c:a", "aac", "-b:a", "192k",
            "-movflags", "+faststart",
            "-shortest", final]
    log("mux voiceover" + (" + captions" if use_ass else "") + " -> out/final.mp4")
    if subprocess.run(cmd).returncode != 0:
        fail("final encode failed")

    video_dur = ffprobe_duration(final)
    if abs(video_dur - audio_dur) > 1.0:
        warn(f"final duration {video_dur:.2f}s deviates from audio "
             f"{audio_dur:.2f}s by >1s — check the schedule")

    # 3) report + manifest
    words = load_json(os.path.join(pdir, "words.json"), [])
    licenses = []
    lic_path = os.path.join(pdir, "licenses.jsonl")
    if os.path.isfile(lic_path):
        with open(lic_path, encoding="utf-8") as f:
            for line in f:
                try:
                    licenses.append(__import__("json").loads(line))
                except Exception:
                    pass
    _write_report(pdir, out_dir, sched, words, licenses, video_dur, audio_dur)
    for extra in ("words.json", "plan.json", "script.md", "licenses.jsonl",
                  "captions.ass"):
        src = os.path.join(pdir, extra) if extra != "captions.ass" else ass
        if os.path.isfile(src):
            shutil.copy2(src, os.path.join(out_dir, extra))

    size_mb = os.path.getsize(final) / 1e6
    log(f"out/final.mp4 — {video_dur:.1f}s, {size_mb:.1f} MB")
    step_summary(f"\n🎬 **out/final.mp4** — {video_dur:.1f}s · "
                 f"{size_mb:.1f} MB · {len(words)} words · "
                 f"{len(licenses)} stock clips")
    save_json(os.path.join(out_dir, "meta.json"), {
        "video_duration": round(video_dur, 3),
        "audio_duration": round(audio_dur, 3),
        "size_mb": round(size_mb, 2),
        "words": len(words),
        "stock_clips": len(licenses),
        "segments": [os.path.basename(s) for s in segments],
    })
    endgroup()
