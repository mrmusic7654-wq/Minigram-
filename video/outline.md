# video/outline.md — how a script becomes a finished MP4

This is the instruction file for anyone (agent, Antigravity, or you) who
turns a script into a video with this pipeline. Read it before authoring or
editing a project.

## Mental model

```
script.md ──► plan.json ──► voiceover + word timings ──► schedule
                │                    │                      │
                │                    ▼                      ▼
                │              captions.ass          beat durations
                ▼                                         │
         stick-figure scenes ──► segments ◄── b-roll footage
                                     │
                                     ▼
                        concat + burn captions + mux
                                     │
                                     ▼
                          video/projects/<name>/out/final.mp4
```

Stages run in this order (each is a module in `pipeline/` with a
`run(pdir=None, project=None)` entry point):

| stage | needs | writes |
|---|---|---|
| plan | script.md + GEMINI_API_KEY (only if plan.json missing) | plan.json |
| validate | plan.json | — |
| tts | script.md (unless voiceover.* provided) | voiceover.tts.mp3, words.json |
| transcribe | user voiceover, no words.json | words.json (whisper) |
| schedule | voiceover | work/schedule.json |
| footage | PEXELS/PIXABAY keys (optional) | footage/\*.mp4, licenses.jsonl |
| render | schedule + plan | work/segments/\*.mp4 |
| captions | words.json | work/captions.ass |
| assemble | segments + voiceover | out/final.mp4, out/report.md |

## Project folder

```
video/projects/<name>/
  script.md        # the narration — REQUIRED, spoken text in markdown
  plan.json        # the edit plan — REQUIRED (hand-authored or Gemini)
  voiceover.mp3    # optional: your own voiceover (else edge-tts generates it)
  work/            # generated: schedule, segments, captions (gitignored)
  out/             # generated: final.mp4 + report (gitignored, uploaded as artifact)
  footage/         # generated: downloaded b-roll (gitignored)
```

Only `script.md`, `plan.json` and an optional user `voiceover.*` are
committed. Everything generated is gitignored and rebuilt each run.

## Writing script.md

- This IS the voiceover text. Markdown is stripped before synthesis:
  headings, bullets, links, emphasis markers all disappear.
- Write like you speak: short sentences, contractions, a clear hook in the
  first line. ~150 words ≈ 1 minute.
- The last line is usually a payoff or CTA — it lands on the outro beat.

## plan.json schema

```json
{
  "size": [1080, 1920],        // vertical 9:16; use [1920, 1080] for landscape
  "fps": 30,
  "nominal": 4,                // seconds the keyframe timeline is authored on
  "voice": "en-US-AriaNeural", // optional edge-tts voice override
  "language": "en",            // optional, for whisper when a voiceover is provided
  "beats": [
    {
      "id": "hook",            // slug, unique: letters/digits/-/_
      "kind": "scene",         // "scene" (stick figure) | "broll" (stock footage)
      "scene": "stick",
      "weight": 1.3,           // share of total runtime (positive number)
      "text": "max ~5 words",  // big on-screen headline (optional for broll)
      "sub": "max ~8 words",   // smaller line under the headline (optional)
      "keys": [                // scene beats: 2-5 keyframes, t non-decreasing
        {"t": 0,    "pose": "stand", "ease": "out"},
        {"t": 1.2,  "pose": "wave",  "ease": "inout"},
        {"t": 3.6,  "pose": "stand", "ease": "in"}
      ],
      "query": "aerial ocean waves coastline"  // broll beats: 3-5 concrete visual words
    }
  ]
}
```

Rules:

- **4–7 beats** covering the script in order. Hook and payoff get higher
  weight; connective tissue gets lower weight. Weights are normalized —
  only relative size matters.
- **Keyframes live on the nominal timeline (0..`nominal` seconds)** and are
  stretched/squeezed to each beat's real duration automatically. Author
  them as if the beat were exactly `nominal` seconds long.
- **eases**: `linear`, `in`, `out`, `inout` (default), `back` (overshoot —
  good for points and reveals).
- **`text`/`sub`** are rendered as a centered headline block at the top of
  the frame. Keep the headline ≤5 words so it never wraps past 3 lines.
- **broll queries** must be concrete visual nouns (objects, places,
  actions). Never brands, never recognizable people. If footage can't be
  fetched, the beat degrades to a placeholder card automatically — the
  video still renders.

## Pose vocabulary (all 19)

| pose | reads as | typical use |
|---|---|---|
| stand | neutral rest | open, close, between ideas |
| idle | stand + micro-sway | long neutral stretches |
| wave / wave2 | arm raised, two swing phases | hook, outro, greeting |
| point / point2 | arm out to screen right | "look at this", list items |
| talk / talk2 | conversational gestures | narration-heavy beats |
| walk / walk2 | stride, two phases | transitions, "moving on" |
| run | fast stride | urgency, montages |
| jump | airborne, arms up | excitement, wins |
| cheer | arms up, head back | payoff, celebration |
| shrug / shrug2 | palms-up uncertainty | "or not", twists, jokes |
| nod / nod2 | head down / up | agreement, beats, emphasis |
| lookup | head tilted up | wonder, "what if", skyward |
| write | leaning over, arm down | lists, planning, notes |

Blend two poses per beat at minimum (start and end) so the figure is never
frozen; three or four keyframes read better. Consecutive beats should not
repeat the same pattern.

## B-roll + licensing

- Only Pexels License and Pixabay Content License clips are fetched — both
  allow free commercial use without attribution. Every clip is recorded in
  `licenses.jsonl` (copied into `out/` with the video).
- Music is NOT fetched by the pipeline. If you add music yourself, verify
  it yourself: Content ID claims are the #1 monetization risk for faceless
  channels. Free-for-YouTube libraries (e.g. YouTube Audio Library) are the
  safe default.
- Do not commit downloaded footage (`footage/` is gitignored).

## Captions

Generated from `words.json` (edge-tts boundaries or whisper), not typed:
≤4 words per cue, ≤1.6 s per cue, early break on pauses >0.55 s. Style is
fixed in `pipeline/captions.py` (DejaVu Sans, size = height/26, bottom
margin = height/6). To change caption styling, edit `_ass_header()` there.

## Running

```bash
# locally (needs python3 + ffmpeg, or `pip install -r pipeline/requirements.txt`)
python video/pipeline/run.py --project _demo

# in CI (free on this public repo): dispatch the workflow
gh workflow run video-edit.yml -f project=_demo

# subsets of stages (fast iteration)
gh workflow run video-edit.yml -f project=_demo -f stages=schedule,render,captions,assemble
```

Engines: `github` (default, free hosted runner) or `instabox` (offload to
an InstaBox machine; experimental, needs INSTABOX_API_KEY).

## Secrets (repo Settings → Secrets and variables → Actions)

| secret | required for | without it |
|---|---|---|
| PEXELS_API_KEY | real b-roll | placeholder cards (warn, still renders) |
| PIXABAY_API_KEY | b-roll fallback | same |
| GEMINI_API_KEY | auto plan from script only | plan.json must be hand-authored |
| INSTABOX_API_KEY | engine=instabox | use engine=github |

The pipeline never fails because a footage/plan key is missing — it
degrades with warnings.

## QC checklist before publishing

1. `out/final.mp4` opens, duration ≈ voiceover duration (±1 s).
2. `out/report.md` — every b-roll beat shows a source URL + license, or is
   an intentional placeholder.
3. Watch with sound: captions sync at word level, no cue sits on screen
   after its words were spoken.
4. Figures stay inside frame; headline never covers the figure's head.
5. Spot-check 2–3 frames of each scene pose against the table above.
