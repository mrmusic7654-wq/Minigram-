"""Shared helpers for the video pipeline (paths, logging, subprocess, ffprobe)."""
import json
import os
import re
import shutil
import subprocess
import sys

PIPELINE_DIR = os.path.dirname(os.path.abspath(__file__))
VIDEO_DIR = os.path.dirname(PIPELINE_DIR)          # video/
REPO_ROOT = os.path.dirname(VIDEO_DIR)
PROJECTS_DIR = os.path.join(VIDEO_DIR, "projects")
TEMPLATES_DIR = os.path.join(VIDEO_DIR, "templates")

# Keep in sync with the POSES table in render_scenes.py
POSE_NAMES = [
    "stand", "idle", "wave", "wave2", "point", "point2", "talk", "talk2",
    "walk", "walk2", "run", "jump", "cheer", "shrug", "shrug2",
    "nod", "nod2", "lookup", "write",
]

# Identical encode settings for EVERY intermediate segment so the final
# concat+encode pass sees uniform input (resolution, fps, codec, pix_fmt).
SEG_ENCODE = [
    "-c:v", "libx264", "-preset", "medium", "-crf", "18",
    "-pix_fmt", "yuv420p",
]

DEFAULT_SIZE = [1080, 1920]
DEFAULT_FPS = 30
DEFAULT_NOMINAL = 4.0   # seconds a scene's keyframes are authored against


def is_actions():
    return os.environ.get("GITHUB_ACTIONS") == "true"


def log(msg=""):
    print(msg, flush=True)


def notice(msg):
    print(f"::notice::{msg}" if is_actions() else f"NOTE: {msg}", flush=True)


def warn(msg):
    print(f"::warning::{msg}" if is_actions() else f"WARN: {msg}", flush=True)


def fail(msg, code=1):
    print(f"::error::{msg}" if is_actions() else f"ERROR: {msg}", flush=True)
    sys.exit(code)


def group(title):
    print(f"::group::{title}" if is_actions() else f"\n=== {title} ===", flush=True)


def endgroup():
    if is_actions():
        print("::endgroup::", flush=True)


def step_summary(markdown):
    path = os.environ.get("GITHUB_STEP_SUMMARY")
    if path:
        with open(path, "a", encoding="utf-8") as f:
            f.write(markdown + "\n")


def project_dir(name):
    if not name or not re.fullmatch(r"[A-Za-z0-9_][A-Za-z0-9._-]*", name):
        fail(f"invalid project name: {name!r} (allowed: letters, digits, . _ -)")
    d = os.path.join(PROJECTS_DIR, name)
    if not os.path.isdir(d):
        fail(f"project not found: video/projects/{name}")
    return d


def load_json(path, default=None):
    if not os.path.isfile(path):
        return default
    with open(path, encoding="utf-8") as f:
        return json.load(f)


def save_json(path, data):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as f:
        json.dump(data, f, indent=2, ensure_ascii=False)
        f.write("\n")


def run(cmd, cwd=None, check=True, env=None):
    cmd = [str(c) for c in cmd]
    log("$ " + " ".join(cmd))
    r = subprocess.run(cmd, cwd=cwd, env=env)
    if check and r.returncode != 0:
        fail(f"command failed (exit {r.returncode}): {cmd[0]}")
    return r.returncode


def which_or_fail(name, hint):
    if not shutil.which(name):
        fail(f"required tool not found: {name} — {hint}")
    return name


def find_voiceover(pdir):
    """Return the project's voiceover file, or None. Prefers user-provided
    (voiceover.wav / .mp3 / .m4a / .ogg / .flac) over generated (voiceover.tts.*)."""
    if not os.path.isdir(pdir):
        return None
    entries = sorted(os.listdir(pdir))
    user = [e for e in entries
            if e.lower().startswith("voiceover.")
            and not e.lower().startswith("voiceover.tts.")
            and e.lower().rsplit(".", 1)[-1] in ("wav", "mp3", "m4a", "ogg", "flac")]
    gen = [e for e in entries
           if e.lower().startswith("voiceover.tts.")]
    for e in user + gen:
        path = os.path.join(pdir, e)
        if os.path.isfile(path) and os.path.getsize(path) > 0:
            return path
    return None


def find_ffmpeg():
    """ffmpeg binary: PATH first, then the imageio-ffmpeg bundled build."""
    exe = shutil.which("ffmpeg")
    if exe:
        return exe
    try:
        import imageio_ffmpeg
        return imageio_ffmpeg.get_ffmpeg_exe()
    except ImportError:
        return None


def ffprobe_duration(path):
    """Media duration in seconds. Prefers ffprobe; falls back to parsing
    `ffmpeg -i` stderr (useful in minimal environments)."""
    if shutil.which("ffprobe"):
        r = subprocess.run(
            ["ffprobe", "-v", "error", "-show_entries", "format=duration",
             "-of", "csv=p=0", path],
            capture_output=True, text=True)
        if r.returncode == 0 and r.stdout.strip():
            try:
                return float(r.stdout.strip())
            except ValueError:
                pass
    ffmpeg = find_ffmpeg()
    if not ffmpeg:
        fail("ffmpeg not found — install ffmpeg (apt install ffmpeg) or "
             "pip install imageio-ffmpeg")
    r = subprocess.run([ffmpeg, "-hide_banner", "-i", path],
                       capture_output=True, text=True)
    m = re.search(r"Duration:\s*(\d+):(\d+):(\d+\.\d+)", r.stderr)
    if m:
        h, mnt, s = m.groups()
        return int(h) * 3600 + int(mnt) * 60 + float(s)
    fail(f"could not determine duration of {path}")


def fmt_ass_time(t):
    """Seconds -> ASS timestamp h:mm:ss.cs"""
    t = max(0.0, t)
    h = int(t // 3600)
    m = int((t % 3600) // 60)
    s = t % 60
    return f"{h}:{m:02d}:{s:05.2f}"
