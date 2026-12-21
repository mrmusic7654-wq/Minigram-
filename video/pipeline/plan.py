"""Generate plan.json from script.md using the Gemini API (optional stage).

Skipped when plan.json already exists. Needs the GEMINI_API_KEY repo secret.
The plan is validated before it is saved; one repair retry is attempted with
the validation errors fed back to the model.
"""
import json
import os
import re

from common import (DEFAULT_NOMINAL, POSE_NAMES, endgroup, fail, group, load_json,
                    log, project_dir, save_json, warn)
from validate import validate_plan

API_ROOT = "https://generativelanguage.googleapis.com/v1beta"
DEFAULT_MODEL = "gemini-2.5-flash"

SYSTEM = """You are the edit planner for a faceless YouTube-style video pipeline.
You turn a script into a JSON edit plan. You output ONLY JSON, no markdown,
no commentary.

Schema:
{
  "size": [1080, 1920],
  "fps": 30,
  "nominal": 4,
  "beats": [
    {
      "id": "slug",
      "kind": "scene" | "broll",
      "scene": "stick",
      "weight": 1.0,
      "text": "max 5 words shown on screen",
      "sub": "optional max 8 words",
      "keys": [{"t": 0, "pose": "stand", "ease": "inout"},
               {"t": 2, "pose": "wave"}],
      "query": "broll only: 3-5 concrete visual words"
    }
  ]
}

Rules:
- 4 to 7 beats covering the whole script in order.
- "weight" is the share of total runtime; scale it to the importance of
  each script section (hook and payoff get more).
- scene beats: 2-5 keyframes, t in seconds on a 0..4 nominal timeline
  (nominal field above), never decreasing. ease: linear|in|out|inout|back.
- Pick poses ONLY from this list: {poses}.
- broll beats: only where real-world footage helps; query must be a concrete
  visual (objects, places, actions) — never brand names or recognizable
  people. Prefer scene beats: they cost nothing and cannot fail licensing.
- text is a short on-screen headline; sub is a smaller line under it.
- Do not repeat the same keyframe pattern on consecutive scene beats.
- "size" [1080,1920] is vertical 9:16; "fps" 30; "nominal" 4.
"""


def _call_gemini(api_key, model, prompt):
    import requests
    url = f"{API_ROOT}/models/{model}:generateContent"
    body = {
        "contents": [{"role": "user", "parts": [{"text": prompt}]}],
        "systemInstruction": {"parts": [{"text": SYSTEM.format(
            poses=", ".join(POSE_NAMES))}]},
        "generationConfig": {"responseMimeType": "application/json",
                             "temperature": 0.7},
    }
    r = requests.post(url, params={"key": api_key}, json=body, timeout=120)
    if r.status_code != 200:
        raise RuntimeError(f"HTTP {r.status_code}: {r.text[:400]}")
    data = r.json()
    parts = (data.get("candidates") or [{}])[0].get("content", {}).get("parts", [])
    text = "".join(p.get("text", "") for p in parts)
    if not text:
        raise RuntimeError(f"empty response: {json.dumps(data)[:400]}")
    return text


def _parse_json(text):
    text = re.sub(r"^```(?:json)?\s*|\s*```$", "", text.strip(), flags=re.M)
    start = text.find("{")
    end = text.rfind("}")
    if start < 0 or end <= start:
        raise ValueError("no JSON object in response")
    return json.loads(text[start:end + 1])


def run(pdir=None, project=None):
    group("plan (Gemini)")
    pdir = pdir or project_dir(project)
    plan_path = os.path.join(pdir, "plan.json")
    if os.path.isfile(plan_path):
        log("plan.json exists — skipping generation")
        endgroup()
        return

    api_key = os.environ.get("GEMINI_API_KEY", "").strip()
    if not api_key:
        fail("plan.json missing and GEMINI_API_KEY is not set — add the "
             "GEMINI_API_KEY repo secret, or create plan.json yourself "
             "(see video/outline.md)")

    script_path = os.path.join(pdir, "script.md")
    if not os.path.isfile(script_path):
        fail("script.md missing — the plan is generated from the script")
    with open(script_path, encoding="utf-8") as f:
        script = f.read()

    words = load_json(os.path.join(pdir, "words.json"), [])
    dur = f"{words[-1]['end']:.0f}s" if words else "unknown"
    model = os.environ.get("GEMINI_MODEL", DEFAULT_MODEL)
    prompt = (f"Script (spoken narration, current word timings end at {dur}):\n"
              f"---\n{script}\n---\n"
              f"Generate the edit plan JSON now.")

    last_err = None
    plan = None
    for attempt in (1, 2):
        if attempt == 2:
            prompt += (f"\n\nYour previous output was rejected: {last_err}. "
                       "Output corrected JSON only.")
        log(f"calling {model} (attempt {attempt})...")
        try:
            raw = _call_gemini(api_key, model, prompt)
            candidate = _parse_json(raw)
        except Exception as e:
            last_err = str(e)
            warn(f"attempt {attempt} failed: {last_err}")
            continue
        errors = validate_plan(candidate, pdir)
        if not errors:
            plan = candidate
            break
        last_err = "; ".join(errors[:6])
        warn(f"plan failed validation: {last_err}")

    if plan is None:
        fail(f"Gemini could not produce a valid plan ({last_err}) — "
             "fix plan.json manually or retry")
    save_json(plan_path, plan)
    log(f"plan.json written: {len(plan['beats'])} beats via {model}")
    endgroup()
