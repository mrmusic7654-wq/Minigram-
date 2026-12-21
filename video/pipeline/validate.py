"""Validate a project folder: script.md, plan.json structure, templates."""
import os

from common import (fail, group, endgroup, load_json, log,
                    project_dir, warn, POSE_NAMES)


def validate_plan(plan, pdir):
    errors = []
    if not isinstance(plan, dict):
        return ["plan.json must be a JSON object"]

    size = plan.get("size", [1080, 1920])
    if (not isinstance(size, list) or len(size) != 2
            or not all(isinstance(x, int) and x > 0 for x in size)):
        errors.append("plan.size must be [width, height] of positive ints")
    fps = plan.get("fps", 30)
    if not isinstance(fps, int) or fps <= 0 or fps > 120:
        errors.append("plan.fps must be an int in 1..120")

    beats = plan.get("beats")
    if not isinstance(beats, list) or not beats:
        return errors + ["plan.beats must be a non-empty list"]

    seen = set()
    for i, b in enumerate(beats):
        where = f"beats[{i}]"
        if not isinstance(b, dict):
            errors.append(f"{where}: must be an object")
            continue
        bid = b.get("id")
        if not isinstance(bid, str) or not bid.replace("-", "").replace("_", "").isalnum():
            errors.append(f"{where}: id must be a slug (letters/digits/-/_), got {bid!r}")
        elif bid in seen:
            errors.append(f"{where}: duplicate id {bid!r}")
        else:
            seen.add(bid)
            where = f"beat {bid!r}"

        kind = b.get("kind")
        if kind == "scene":
            tpl = b.get("scene", "stick")
            if tpl != "stick":
                errors.append(f"{where}: unknown scene {tpl!r} "
                              "(only 'stick' — the PIL pose engine — exists)")
            keys = b.get("keys", [])
            if not isinstance(keys, list) or not keys:
                errors.append(f"{where}: keys must be a non-empty list of "
                              "{t, pose} keyframes")
            else:
                last_t = -1.0
                for j, k in enumerate(keys):
                    if not isinstance(k, dict) or not isinstance(k.get("t"), (int, float)):
                        errors.append(f"{where}: keys[{j}] needs a numeric t")
                        break
                    if k["t"] < last_t:
                        errors.append(f"{where}: keys[{j}].t must be >= previous "
                                      f"({k['t']} < {last_t})")
                        break
                    last_t = float(k["t"])
                    pose = k.get("pose", "stand")
                    if isinstance(pose, str) and pose not in POSE_NAMES:
                        errors.append(f"{where}: keys[{j}].pose {pose!r} not in "
                                      f"known poses: {', '.join(POSE_NAMES)}")
                        break
                    if pose is not None and not isinstance(pose, (str, dict)):
                        errors.append(f"{where}: keys[{j}].pose must be a pose "
                                      "name or an angle object")
                        break
        elif kind == "broll":
            if not isinstance(b.get("query"), str) or not b["query"].strip():
                errors.append(f"{where}: broll beats need a non-empty query")
        else:
            errors.append(f"{where}: kind must be 'scene' or 'broll', got {kind!r}")

        w = b.get("weight", b.get("duration", 1))
        if not isinstance(w, (int, float)) or w <= 0:
            errors.append(f"{where}: weight/duration must be a positive number")

    return errors


def run(pdir=None, project=None):
    group("validate")
    pdir = pdir or project_dir(project)
    name = os.path.basename(pdir)
    log(f"project: video/projects/{name}")

    script = os.path.join(pdir, "script.md")
    if not os.path.isfile(script) or os.path.getsize(script) == 0:
        fail("script.md is missing or empty — the edit starts from a script")
    log(f"script.md: {os.path.getsize(script)} bytes")

    plan = load_json(os.path.join(pdir, "plan.json"))
    if plan is None:
        fail("plan.json missing — the plan stage (Gemini) or your agent must "
             "create it first (see video/outline.md)")
    errors = validate_plan(plan, pdir)
    if errors:
        for e in errors:
            fail(e) if errors[-1] is e and len(errors) == 1 else None
        for e in errors:
            print(f"  - {e}", flush=True)
        fail(f"plan.json has {len(errors)} problem(s)")
    n_scenes = sum(1 for b in plan["beats"] if b["kind"] == "scene")
    n_broll = sum(1 for b in plan["beats"] if b["kind"] == "broll")
    log(f"plan ok: {len(plan['beats'])} beats "
        f"({n_scenes} stick scenes, {n_broll} b-roll), "
        f"size={plan.get('size', [1080, 1920])}, fps={plan.get('fps', 30)}")
    endgroup()
    return plan
