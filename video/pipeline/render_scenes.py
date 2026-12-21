"""Render plan beats to uniform MP4 segments.

Scene beats ('stick'): a deterministic PIL stick-figure animation engine.
  - Poses are sets of joint angles, keyframed over a nominal timeline and
    eased into the beat's real duration. Every frame is a pure function of
    its frame number, so runs are reproducible.
  - Frames are drawn at 2x and downscaled (LANCZOS) for anti-aliasing, then
    streamed into ffmpeg as raw RGB — no intermediate PNGs on disk.

B-roll beats ('broll'): footage/<id>.mp4 is looped, scaled/cropped to the
plan size and trimmed to the beat duration. If the clip is missing (no API
key or fetch failed), the beat falls back to a rendered placeholder card.

All segments share identical encode settings (libx264/crf18/yuv420p/fps) so
the final concat pass sees uniform input.
"""
import math
import os
import shutil
import subprocess

from common import (DEFAULT_FPS, DEFAULT_NOMINAL, DEFAULT_SIZE, SEG_ENCODE,
                    endgroup, fail, group, load_json, log, project_dir, warn)

# ---------------------------------------------------------------------------
# Pose engine
# ---------------------------------------------------------------------------
# Angles are degrees in "limb space": 0 = hanging straight down, positive =
# forward (the direction the figure faces, screen right). Elbow/knee values
# are relative to the upper segment: forearm absolute = shoulder + elbow.
#
# lean   torso tilt from vertical (+ = forward)
# head   head tilt (+ = chin down)
# bounce vertical hip offset in figure-heights (+ = up)
# armF/armB  front/back arm  [shoulder, elbow]
# legF/legB  front/back leg  [hip, knee]
POSES = {
    "stand":  dict(lean=0, head=0, bounce=0, armF=[8, -6], armB=[4, -4], legF=[4, -2], legB=[-4, 2]),
    "idle":   dict(lean=1, head=0, bounce=0.01, armF=[7, -5], armB=[3, -3], legF=[4, -2], legB=[-4, 2]),
    "wave":   dict(lean=-3, head=6, bounce=0, armF=[150, 25], armB=[-6, -4], legF=[5, -2], legB=[-5, 3]),
    "wave2":  dict(lean=-3, head=8, bounce=0.01, armF=[168, -18], armB=[-6, -4], legF=[5, -2], legB=[-5, 3]),
    "point":  dict(lean=5, head=3, bounce=0, armF=[92, -4], armB=[-8, -6], legF=[8, -3], legB=[-8, 4]),
    "point2": dict(lean=5, head=2, bounce=0, armF=[84, -12], armB=[-8, -6], legF=[8, -3], legB=[-8, 4]),
    "talk":   dict(lean=2, head=4, bounce=0, armF=[58, -48], armB=[-6, -8], legF=[5, -2], legB=[-5, 3]),
    "talk2":  dict(lean=3, head=-2, bounce=0.01, armF=[42, -30], armB=[30, -55], legF=[5, -2], legB=[-5, 3]),
    "walk":   dict(lean=6, head=2, bounce=0.02, armF=[-24, -16], armB=[26, -22], legF=[28, -8], legB=[-20, 34]),
    "walk2":  dict(lean=6, head=2, bounce=0, armF=[26, -22], armB=[-24, -16], legF=[-18, 32], legB=[26, -6]),
    "run":    dict(lean=14, head=4, bounce=0.05, armF=[-40, -70], armB=[55, -85], legF=[42, -20], legB=[-30, 70]),
    "jump":   dict(lean=6, head=-6, bounce=0.11, armF=[155, 12], armB=[148, 18], legF=[45, 72], legB=[20, 85]),
    "cheer":  dict(lean=-5, head=-9, bounce=0.03, armF=[162, 10], armB=[150, 16], legF=[12, -4], legB=[-12, 5]),
    "shrug":  dict(lean=-4, head=10, bounce=0, armF=[52, 82], armB=[-46, -76], legF=[6, -2], legB=[-6, 3]),
    "shrug2": dict(lean=-6, head=14, bounce=0.01, armF=[64, 66], armB=[-54, -62], legF=[6, -2], legB=[-6, 3]),
    "nod":    dict(lean=2, head=16, bounce=0, armF=[8, -6], armB=[4, -4], legF=[4, -2], legB=[-4, 2]),
    "nod2":   dict(lean=1, head=-5, bounce=0, armF=[8, -6], armB=[4, -4], legF=[4, -2], legB=[-4, 2]),
    "lookup": dict(lean=-7, head=-20, bounce=0, armF=[24, -34], armB=[-10, -8], legF=[6, -2], legB=[-7, 4]),
    "write":  dict(lean=12, head=9, bounce=0, armF=[82, -58], armB=[-8, -14], legF=[6, -2], legB=[-6, 3]),
}

EASES = {
    "linear": lambda u: u,
    "in": lambda u: u * u,
    "out": lambda u: 1 - (1 - u) ** 2,
    "inout": lambda u: u * u * (3 - 2 * u),
    "back": lambda u: 1 + 2.70158 * (u - 1) ** 3 + 1.70158 * (u - 1) ** 2,
}


def _hex(color, fallback=(255, 255, 255)):
    if isinstance(color, (list, tuple)) and len(color) == 3:
        return tuple(int(c) for c in color)
    try:
        c = color.lstrip("#")
        return tuple(int(c[i:i + 2], 16) for i in (0, 2, 4))
    except Exception:
        return fallback


def _lerp(a, b, u):
    if isinstance(a, list):
        return [x + (y - x) * u for x, y in zip(a, b)]
    return a + (b - a) * u


def pose_at(keys, t):
    """Interpolated pose at nominal time t (seconds) with per-segment easing."""
    first, last = keys[0], keys[-1]
    if t <= first["t"]:
        return _resolve(first)
    if t >= last["t"]:
        return _resolve(last)
    for i in range(len(keys) - 1):
        k0, k1 = keys[i], keys[i + 1]
        if k0["t"] <= t <= k1["t"]:
            span = (k1["t"] - k0["t"]) or 1.0
            u = (t - k0["t"]) / span
            ease = EASES.get(k1.get("ease") or k0.get("ease") or "inout", EASES["inout"])
            u = ease(min(max(u, 0.0), 1.0))
            p0, p1 = _resolve(k0), _resolve(k1)
            out = {}
            for key in p0:
                out[key] = _lerp(p0[key], p1[key], u)
            return out
    return _resolve(last)


def _resolve(key):
    pose = key.get("pose", "stand")
    if isinstance(pose, str):
        base = POSES.get(pose)
        if base is None:
            warn(f"unknown pose {pose!r} — using 'stand'")
            base = POSES["stand"]
        return {k: (list(v) if isinstance(v, list) else v) for k, v in base.items()}
    # Inline pose object: start from stand, override.
    merged = {k: (list(v) if isinstance(v, list) else v) for k, v in POSES["stand"].items()}
    for k, v in (pose or {}).items():
        merged[k] = list(v) if isinstance(v, list) else v
    return merged


# ---------------------------------------------------------------------------
# Frame drawing
# ---------------------------------------------------------------------------
class _Scene:
    """Precomputed static layers for one beat; draws figure per frame."""

    def __init__(self, beat, size, nominal, ss=2):
        from PIL import Image, ImageDraw, ImageFont

        self.W, self.H = size
        self.ss = ss
        self.Ws, self.Hs = self.W * ss, self.H * ss
        self.beat = beat
        self.nominal = nominal
        self._Image, self._ImageDraw = Image, ImageDraw

        style = beat.get("style") or {}
        self.bg1 = _hex(style.get("bg1") or (beat.get("bg") or [None, None])[0] or "#12142e")
        self.bg2 = _hex(style.get("bg2") or (beat.get("bg") or [None, None])[1] or "#2a1f4e")
        self.fig = _hex(style.get("color") or beat.get("color") or "#eef0ff")
        self.accent = _hex(style.get("accent") or beat.get("accent") or "#7cf7d4")

        self.base = self._build_base()
        self.text_layer = self._build_text()

        self.keys = beat.get("keys") or [{"t": 0, "pose": "stand"},
                                         {"t": nominal, "pose": "stand"}]
        self.scale = nominal / max(float(beat.get("duration", nominal)), 0.01)

    def _build_base(self):
        from PIL import Image, ImageDraw

        W, H, ss = self.Ws, self.Hs, self.ss
        # Vertical gradient (1px column, resized — cheap and smooth).
        strip = self._Image.new("RGB", (1, H))
        px = strip.load()
        for y in range(H):
            u = y / max(H - 1, 1)
            px[0, y] = tuple(int(a + (b - a) * u) for a, b in zip(self.bg1, self.bg2))
        base = strip.resize((W, H), self._Image.BILINEAR).convert("RGBA")

        # Soft accent disc behind the figure + ground band.
        overlay = self._Image.new("RGBA", (W, H), (0, 0, 0, 0))
        d = ImageDraw.Draw(overlay)
        cx, cy, r = W // 2, int(H * 0.60), int(W * 0.34)
        d.ellipse([cx - r, cy - r, cx + r, cy + r],
                  fill=self.accent + (26,))
        gy = int(H * 0.80)
        d.rectangle([0, gy, W, H], fill=(0, 0, 0, 46))
        base = self._Image.alpha_composite(base, overlay)

        d = ImageDraw.Draw(base)
        lw = max(3, int(0.0035 * H))
        dim = tuple(int(c * 0.55) for c in self.accent)
        d.line([int(W * 0.08), gy, int(W * 0.92), gy], fill=dim + (200,), width=lw)
        return base

    def _font(self, bold, px):
        from PIL import ImageFont
        path = ("/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf" if bold
                else "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf")
        try:
            return ImageFont.truetype(path, px)
        except OSError:
            return ImageFont.load_default()

    def _wrap(self, text, font, max_w):
        from PIL import ImageDraw, Image
        words, lines, cur = text.split(), [], ""
        probe = ImageDraw.Draw(self._Image.new("RGB", (8, 8)))
        for w in words:
            trial = f"{cur} {w}".strip()
            if probe.textlength(trial, font=font) <= max_w or not cur:
                cur = trial
            else:
                lines.append(cur)
                cur = w
        if cur:
            lines.append(cur)
        return lines

    def _build_text(self):
        from PIL import Image, ImageDraw

        W, H, ss = self.Ws, self.Hs, self.ss
        layer = self._Image.new("RGBA", (W, H), (0, 0, 0, 0))
        d = ImageDraw.Draw(layer)
        title = (self.beat.get("text") or "").strip()
        sub = (self.beat.get("sub") or "").strip()
        if not title and not sub:
            return layer

        max_w = int(W * 0.86)
        # H is already the supersampled height — do NOT multiply by ss again.
        t_size = int(H * 0.048)
        font = self._font(True, t_size)
        lines = self._wrap(title, font, max_w) if title else []
        # Shrink to fit at most 3 lines.
        while len(lines) > 3 and t_size > int(H * 0.03):
            t_size = int(t_size * 0.88)
            font = self._font(True, t_size)
            lines = self._wrap(title, font, max_w) if title else []

        y = int(H * 0.065)
        shadow = (0, 0, 0, 150)
        for line in lines:
            w = d.textlength(line, font=font)
            x = (W - w) // 2
            d.text((x + int(4 * ss), y + int(4 * ss)), line, font=font, fill=shadow)
            d.text((x, y), line, font=font, fill=(255, 255, 255, 255))
            y += int(t_size * 1.18)

        if sub:
            s_size = int(H * 0.026)
            s_font = self._font(False, s_size)
            s_lines = self._wrap(sub, s_font, max_w)
            y += int(H * 0.012)
            for line in s_lines:
                w = d.textlength(line, font=s_font)
                x = (W - w) // 2
                d.text((x + int(3 * ss), y + int(3 * ss)), line, font=s_font, fill=shadow)
                d.text((x, y), line, font=s_font, fill=self.accent + (255,))
                y += int(s_size * 1.25)
        return layer

    # -- figure ------------------------------------------------------------
    def _seg(self, d, p, ang, length, width, color):
        """Draw a limb segment from p at angle ang (deg, 0=down, +=fwd)."""
        a = math.radians(ang)
        q = (p[0] + math.sin(a) * length, p[1] + math.cos(a) * length)
        d.line([p, q], fill=color, width=width)
        r = width // 2
        d.ellipse([q[0] - r, q[1] - r, q[0] + r, q[1] + r], fill=color)
        return q

    def draw_figure(self, img, pose):
        from PIL import ImageDraw

        d = ImageDraw.Draw(img)
        W, H, ss = self.Ws, self.Hs, self.ss
        Fh = 0.44 * H                      # figure height
        gy = int(H * 0.80)                 # ground line
        hip_y = gy - 0.39 * Fh + (pose.get("bounce", 0) * Fh)
        hip_x = W * 0.5
        hip = (hip_x, hip_y)

        lw = max(4, int(0.034 * Fh))
        col_front = self.fig + (255,)
        col_back = tuple(int(c * 0.58) for c in self.fig) + (255,)

        # Proportions (fractions of figure height)
        thigh, shin = 0.20 * Fh, 0.19 * Fh
        torso = 0.33 * Fh
        neck = 0.05 * Fh
        head_r = 0.078 * Fh

        lean = pose.get("lean", 0)
        # Limb space: 0=down, +=forward, so "up, leaning forward" = 180 - lean.
        a_torso = 180 - lean
        a = math.radians(a_torso)
        shoulder = (hip[0] + math.sin(a) * torso, hip[1] + math.cos(a) * torso)
        d.line([hip, shoulder], fill=col_front, width=lw)
        r = lw // 2
        d.ellipse([shoulder[0] - r, shoulder[1] - r, shoulder[0] + r, shoulder[1] + r],
                  fill=col_front)

        # Head (tilts forward for positive head/nod, back for lookup)
        head_ang = 180 - lean * 0.6 - pose.get("head", 0) * 0.7
        ha = math.radians(head_ang)
        head_c = (shoulder[0] + math.sin(ha) * (neck + head_r),
                  shoulder[1] + math.cos(ha) * (neck + head_r))
        d.ellipse([head_c[0] - head_r, head_c[1] - head_r,
                   head_c[0] + head_r, head_c[1] + head_r],
                  outline=col_front, width=lw)
        # Eye: offset toward the facing direction, rotated by head tilt.
        eye_a = math.radians(pose.get("head", 0) * 0.7 + lean * 0.6)
        eye = (head_c[0] + math.cos(eye_a) * head_r * 0.42,
               head_c[1] + math.sin(eye_a) * head_r * 0.42 - head_r * 0.08)
        er = max(2, int(head_r * 0.16))
        d.ellipse([eye[0] - er, eye[1] - er, eye[0] + er, eye[1] + er],
                  fill=col_front)

        # Legs (back first), hip offset for depth so both legs read
        off = lw * 0.7
        for side, col, dx in (("legB", col_back, -off), ("legF", col_front, off)):
            sh, kn = pose.get(side, [0, 0])
            hip_s = (hip[0] + dx * 0.6, hip[1])
            knee = self._seg(d, hip_s, sh, thigh, lw, col)
            self._seg(d, knee, sh + kn, shin, lw, col)
        # Arms (back first) — attach just outside the torso edge so they
        # don't disappear into the body line.
        for side, col, dx in (("armB", col_back, -off), ("armF", col_front, off)):
            sh, el = pose.get(side, [0, 0])
            sh_p = (shoulder[0] + dx * 1.4, shoulder[1] + lw * 0.3)
            elbow = self._seg(d, sh_p, sh, 0.165 * Fh, lw, col)
            self._seg(d, elbow, sh + el, 0.15 * Fh, lw, col)

    def frame(self, t_real):
        """RGB frame (1x) at real time t; keys live on the nominal timeline."""
        pose = pose_at(self.keys, t_real * self.scale)
        img = self.base.copy()
        self.draw_figure(img, pose)
        if self.text_layer.getbbox():
            img = self._Image.alpha_composite(img, self.text_layer)
        rgb = img.convert("RGB")
        if self.ss != 1:
            rgb = rgb.resize((self.W, self.H), self._Image.LANCZOS)
        return rgb


# ---------------------------------------------------------------------------
# ffmpeg plumbing
# ---------------------------------------------------------------------------
def _ffmpeg():
    exe = shutil.which("ffmpeg")
    if exe:
        return exe
    try:
        import imageio_ffmpeg
        return imageio_ffmpeg.get_ffmpeg_exe()
    except ImportError:
        fail("ffmpeg not found — install it (apt install ffmpeg) or "
             "pip install imageio-ffmpeg")


def _has_filter(ffmpeg, name):
    try:
        out = subprocess.run([ffmpeg, "-hide_banner", "-filters"],
                             capture_output=True, text=True, timeout=30)
        return name in out.stdout
    except Exception:
        return False


def _encode_scene(scene, fps, frames, out_path, ffmpeg):
    """Stream raw RGB frames into ffmpeg stdin -> H.264 segment."""
    W, H = scene.W, scene.H
    cmd = [ffmpeg, "-y", "-hide_banner", "-loglevel", "error",
           "-f", "rawvideo", "-pix_fmt", "rgb24", "-s", f"{W}x{H}",
           "-r", str(fps), "-i", "-",
           *SEG_ENCODE, "-r", str(fps), "-g", str(fps * 2), out_path]
    proc = subprocess.Popen(cmd, stdin=subprocess.PIPE)
    try:
        for i in range(frames):
            img = scene.frame(i / fps)
            proc.stdin.write(img.tobytes())
    finally:
        proc.stdin.close()
    ret = proc.wait()
    if ret != 0:
        fail(f"ffmpeg scene encode failed (exit {ret}) for {out_path}")


def _encode_broll(clip, duration, size, fps, out_path, ffmpeg, text=None):
    W, H = size
    vf = (f"scale={W}:{H}:force_original_aspect_ratio=increase,"
          f"crop={W}:{H},fps={fps},setsar=1")
    cmd = [ffmpeg, "-y", "-hide_banner", "-loglevel", "error",
           "-stream_loop", "-1", "-i", clip, "-t", f"{duration:.3f}",
           "-vf", vf, *SEG_ENCODE, "-r", str(fps),
           "-g", str(fps * 2), out_path]
    ret = subprocess.run(cmd).returncode
    if ret != 0:
        fail(f"ffmpeg b-roll encode failed (exit {ret}) for {clip}")


# ---------------------------------------------------------------------------
# Stage entry point
# ---------------------------------------------------------------------------
def run(pdir=None, project=None):
    group("render")
    pdir = pdir or project_dir(project)
    work = os.path.join(pdir, "work")
    sched = load_json(os.path.join(work, "schedule.json"))
    if sched is None:
        fail("schedule.json missing — run the schedule stage first")
    segdir = os.path.join(work, "segments")
    shutil.rmtree(segdir, ignore_errors=True)
    os.makedirs(segdir, exist_ok=True)

    fps = int(sched.get("fps", DEFAULT_FPS))
    size = tuple(sched.get("size", DEFAULT_SIZE))
    nominal = float((load_json(os.path.join(pdir, "plan.json")) or {})
                    .get("nominal", DEFAULT_NOMINAL))
    ffmpeg = _ffmpeg()
    has_drawtext = _has_filter(ffmpeg, "drawtext")

    # PIL is imported here so early stages don't need it.
    try:
        import PIL  # noqa: F401
    except ImportError:
        fail("Pillow not installed — pip install -r video/pipeline/requirements.txt")

    rendered = []
    for idx, beat in enumerate(sched["beats"]):
        seg = os.path.join(segdir, f"{idx:03d}_{beat['id']}.mp4")
        dur = float(beat["duration"])
        frames = int(beat["frames"])
        if beat["kind"] == "broll":
            clip = os.path.join(pdir, "footage", f"{beat['id']}.mp4")
            if os.path.isfile(clip) and os.path.getsize(clip) > 10_000:
                _encode_broll(clip, dur, size, fps, seg, ffmpeg)
                log(f"  [{idx}] {beat['id']}: b-roll {os.path.basename(clip)} "
                    f"({dur:.2f}s)")
                rendered.append(seg)
                continue
            warn(f"  [{idx}] {beat['id']}: no footage — rendering placeholder "
                 f"card for {beat.get('query', '?')!r}")
            beat = {**beat, "kind": "scene",
                    "text": beat.get("text") or beat.get("query", ""),
                    "sub": beat.get("sub") or "footage placeholder — "
                                              "add API keys",
                    "keys": [{"t": 0, "pose": "stand"},
                             {"t": nominal * 0.4, "pose": "nod"},
                             {"t": nominal * 0.7, "pose": "shrug"},
                             {"t": nominal, "pose": "stand"}]}

        scene = _Scene(beat, size, nominal)
        _encode_scene(scene, fps, frames, seg, ffmpeg)
        log(f"  [{idx}] {beat['id']}: {frames} frames ({dur:.2f}s) -> "
            f"{os.path.basename(seg)}")
        rendered.append(seg)

    missing = [s for s in (os.path.join(segdir, f"{i:03d}_{b['id']}.mp4")
                           for i, b in enumerate(sched["beats"]))
               if not os.path.isfile(s)]
    if missing:
        fail(f"missing segments: {', '.join(os.path.basename(m) for m in missing)}")
    log(f"{len(rendered)} segments in work/segments/")
    endgroup()
