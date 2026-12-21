"""Stage orchestrator for the video pipeline.

Usage:
  python run.py --project NAME [--stages plan,validate,tts,...]

Stages run in a fixed order; --stages subsets it. Every stage is idempotent
where practical (existing outputs are reused), so re-running after a fix is
cheap.
"""
import argparse
import os
import sys
import time

# Allow sibling imports regardless of cwd.
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

from common import endgroup, fail, group, log, project_dir, step_summary

STAGES = [
    ("plan", "plan"),            # script.md -> plan.json (Gemini, if missing)
    ("validate", "validate"),    # plan + script sanity
    ("tts", "tts"),              # edge-tts voiceover if none provided
    ("transcribe", "transcribe"),# whisper word timings if none exist
    ("schedule", "schedule"),    # beat durations from audio length
    ("footage", "footage"),      # fetch b-roll clips (keys from secrets)
    ("render", "render_scenes"), # stick figures + b-roll -> segments
    ("captions", "captions"),    # words.json -> captions.ass
    ("assemble", "assemble"),    # concat + burn + mux -> out/final.mp4
]


def main():
    ap = argparse.ArgumentParser(description="Minigram video pipeline")
    ap.add_argument("--project", default=os.environ.get("PROJECT"),
                    help="folder name under video/projects/")
    ap.add_argument("--stages", default="all",
                    help=f"comma list or 'all' ({','.join(s for s, _ in STAGES)})")
    args = ap.parse_args()
    if not args.project:
        fail("no project given (use --project or set PROJECT)")

    pdir = project_dir(args.project)  # validates name + existence
    if args.stages.strip().lower() == "all":
        wanted = [s for s, _ in STAGES]
    else:
        wanted = [s.strip() for s in args.stages.split(",") if s.strip()]
        known = {s for s, _ in STAGES}
        unknown = [s for s in wanted if s not in known]
        if unknown:
            fail(f"unknown stages: {', '.join(unknown)} (known: {', '.join(known)})")

    log(f"project: video/projects/{args.project}")
    log(f"stages:  {', '.join(wanted)}")

    t0 = time.time()
    for name, modname in STAGES:
        if name not in wanted:
            continue
        mod = __import__(modname)
        started = time.time()
        mod.run(pdir=pdir)
        step_summary(f"- stage `{name}`: {time.time() - started:.1f}s")
    total = time.time() - t0
    log(f"\nall done in {total:.1f}s")
    step_summary(f"\n✅ pipeline finished in {total:.1f}s")


if __name__ == "__main__":
    main()
