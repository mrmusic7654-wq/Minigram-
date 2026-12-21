"""Compute exact per-beat timings from the audio duration and plan weights.

Writes work/schedule.json:
  {audio, audio_duration, video_duration, fps, size, beats: [{...plan beat..., start, end, frames}]}
Beat durations are proportional to weight (or explicit duration), snapped to
the frame grid, and sum to round(audio_duration * fps) frames exactly — so the
video track and the voiceover stay in sync to the frame.
"""
import math
import os

from common import (DEFAULT_FPS, DEFAULT_SIZE, endgroup, fail, ffprobe_duration,
                    find_voiceover, group, load_json, log, project_dir, save_json,
                    step_summary)


def _distribute(total_frames, weights, n):
    """Largest-remainder allocation of total_frames across n beats, each >= 1."""
    wsum = sum(weights)
    raw = [w / wsum * total_frames for w in weights]
    frames = [max(1, math.floor(x)) for x in raw]
    # If min-1 flooring overshot (very short audio, many beats), steal from
    # the largest beats until we are back at total_frames (never below 1).
    while sum(frames) > total_frames:
        i = max(range(n), key=lambda i: frames[i])
        if frames[i] <= 1:
            break
        frames[i] -= 1
    # Hand out the remainder by largest fractional part.
    rem = total_frames - sum(frames)
    order = sorted(range(n), key=lambda i: raw[i] - math.floor(raw[i]), reverse=True)
    i = 0
    while rem > 0:
        frames[order[i % n]] += 1
        rem -= 1
        i += 1
    return frames


def run(pdir=None, project=None):
    group("schedule")
    pdir = pdir or project_dir(project)
    plan = load_json(os.path.join(pdir, "plan.json"))
    if plan is None:
        fail("plan.json missing")

    audio = find_voiceover(pdir)
    if not audio:
        fail("no voiceover found — the tts stage should have produced one")
    audio_dur = ffprobe_duration(audio)
    if audio_dur < 1.0:
        fail(f"voiceover is only {audio_dur:.2f}s long")

    fps = int(plan.get("fps", DEFAULT_FPS))
    size = plan.get("size", DEFAULT_SIZE)
    beats = plan["beats"]
    n = len(beats)
    total_frames = max(n, round(audio_dur * fps))
    weights = [float(b.get("weight", b.get("duration", 1))) for b in beats]
    frames = _distribute(total_frames, weights, n)

    sched_beats = []
    t = 0.0
    for b, f in zip(beats, frames):
        dur = f / fps
        entry = dict(b)
        entry.update({
            "start": round(t, 4),
            "end": round(t + dur, 4),
            "duration": round(dur, 4),
            "frames": f,
        })
        sched_beats.append(entry)
        t += dur
    video_dur = sum(frames) / fps

    work = os.path.join(pdir, "work")
    save_json(os.path.join(work, "schedule.json"), {
        "audio": os.path.relpath(audio, pdir),
        "audio_duration": round(audio_dur, 4),
        "video_duration": round(video_dur, 4),
        "fps": fps,
        "size": size,
        "beats": sched_beats,
    })

    log(f"audio: {os.path.basename(audio)} {audio_dur:.2f}s -> "
        f"{total_frames} frames @ {fps}fps ({n} beats)")
    lines = ["| beat | kind | start | end | dur |", "|---|---|---|---|---|"]
    for b in sched_beats:
        lines.append(f"| {b['id']} | {b['kind']} | {b['start']:.2f} | "
                     f"{b['end']:.2f} | {b['duration']:.2f} |")
        log(f"  {b['id']:<16} {b['kind']:<6} {b['start']:7.2f} -> "
            f"{b['end']:7.2f}  ({b['duration']:.2f}s, {b['frames']}f)")
    step_summary("**Schedule**\n\n" + "\n".join(lines))
    if abs(video_dur - audio_dur) > 0.5:
        log(f"note: video {video_dur:.2f}s vs audio {audio_dur:.2f}s "
            "(final pass pads/trims to the audio)")
    endgroup()
    return sched_beats
