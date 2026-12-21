# video/ — zero-cost faceless video pipeline

Turns `script.md` → `out/final.mp4`: synthetic voiceover, stick-figure
animation, stock b-roll, word-synced captions. Runs free on this public
repo's GitHub Actions (or an InstaBox machine). No editing suite, no
render farm, no per-video cost.

**Start with [outline.md](outline.md)** — it's the full spec: plan schema,
pose vocabulary, licensing rules, QC checklist.

## Make a video (the 60-second version)

1. Create `video/projects/<name>/` with a `script.md` (the narration).
   Optionally drop in your own `voiceover.mp3` and a `plan.json`
   (copy `_demo/plan.json` and edit — see outline.md for the schema).
2. Dispatch the workflow:

   ```bash
   gh workflow run video-edit.yml -f project=<name>
   gh run watch            # watch it live
   gh run download         # grab out/final.mp4 + report.md
   ```

   Or ask the agent — it will author the plan, dispatch, watch, and hand
   you the artifact.

3. If `plan.json` is missing and `GEMINI_API_KEY` is set, the plan stage
   generates one from the script automatically (validated before use).

## Secrets (Settings → Secrets and variables → Actions)

| secret | who needs it | effect if missing |
|---|---|---|
| `PEXELS_API_KEY` | b-roll footage | placeholder cards, warn only |
| `PIXABAY_API_KEY` | b-roll fallback | same |
| `GEMINI_API_KEY` | auto plan generation | hand-author plan.json (or let the agent) |
| `INSTABOX_API_KEY` | `engine=instabox` offload | use `engine=github` |

Add them yourself (values never go through chat):

- UI: repo **Settings → Secrets and variables → Actions → New repository secret**
- CLI: `gh secret set PEXELS_API_KEY` (prompts invisibly for the value)

The pipeline degrades gracefully without any of them — `_demo` renders
end-to-end with zero secrets (b-roll beats become placeholder cards).

## Engines

- **github** (default): GitHub-hosted ubuntu runner. Free and unlimited
  on this public repo. ~5–10 min for a 45–60 s vertical video.
- **instabox**: same pipeline on an InstaBox machine (free tier: 1 machine,
  4 vCPU / 8 GiB). Experimental. `gh workflow run video-edit.yml -f
  project=<name> -f engine=instabox`.

## Layout

```
video/
  outline.md          # the spec — read this first
  README.md           # this file
  pipeline/           # stage modules + run.py orchestrator
  projects/_demo/     # reference project: script.md + plan.json
  projects/<yours>/   # your projects live here
```

Generated files (`work/`, `out/`, `footage/`, `words.json`,
`voiceover.tts.*`, `licenses.jsonl`) are gitignored; each CI run rebuilds
them from committed inputs.

## Local run

```bash
python3 -m venv .venv-video && . .venv-video/bin/activate
pip install -r video/pipeline/requirements.txt   # + system ffmpeg
python video/pipeline/run.py --project _demo
# → video/projects/_demo/out/final.mp4
```

Stages are idempotent; re-run subsets with
`--stages schedule,render,captions,assemble`.
