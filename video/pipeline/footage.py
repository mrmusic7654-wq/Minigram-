"""Fetch stock b-roll for 'broll' beats from Pexels / Pixabay.

Requires PEXELS_API_KEY and/or PIXABAY_API_KEY (repo secrets). Downloads land
in footage/<beat-id>.mp4 and every clip is recorded in licenses.jsonl so the
final video ships with an auditable source list. Beats whose clip cannot be
fetched fall back to a rendered placeholder card at render time.

Only licenses that permit free commercial use without attribution are used:
  - Pexels License       https://www.pexels.com/license/
  - Pixabay Content License  https://pixabay.com/service/terms/
"""
import datetime
import json
import os

import requests

from common import (DEFAULT_SIZE, endgroup, group, load_json, log, project_dir,
                    warn)

UA = {"User-Agent": "minigram-video-pipeline/1.0"}
TIMEOUT = (15, 120)
MAX_BYTES = 300 * 1024 * 1024  # refuse absurd downloads


def _now():
    return datetime.datetime.now(datetime.timezone.utc).isoformat(timespec="seconds")


def _pick_pexels_file(video, portrait):
    files = [f for f in video.get("video_files") or []
             if f.get("link") and f.get("file_type") == "video/mp4"]
    if not files:
        return None

    def score(f):
        w, h = f.get("width") or 0, f.get("height") or 0
        short = min(w, h) or 1
        # Prefer >=720 short edge, closest to 1080, avoid 4K bloat.
        return (0 if short >= 720 else 1, abs(short - 1080))

    files.sort(key=score)
    return files[0]["link"]


def _fetch_pexels(query, portrait, key):
    r = requests.get(
        "https://api.pexels.com/videos/search",
        params={"query": query, "per_page": 20,
                "orientation": "portrait" if portrait else "landscape"},
        headers={**UA, "Authorization": key}, timeout=TIMEOUT)
    r.raise_for_status()
    for video in r.json().get("videos") or []:
        link = _pick_pexels_file(video, portrait)
        if link:
            return {
                "source": "pexels",
                "source_id": str(video.get("id")),
                "page_url": video.get("url"),
                "file_url": link,
                "license": "Pexels License",
                "license_url": "https://www.pexels.com/license/",
                "author": (video.get("user") or {}).get("name"),
            }
    return None


def _fetch_pixabay(query, key):
    r = requests.get(
        "https://pixabay.com/api/videos/",
        params={"key": key, "q": query, "per_page": 20, "safesearch": "true"},
        headers=UA, timeout=TIMEOUT)
    r.raise_for_status()
    for hit in r.json().get("hits") or []:
        vids = hit.get("videos") or {}
        pick = vids.get("large") or vids.get("medium") or vids.get("small")
        if pick and pick.get("url"):
            return {
                "source": "pixabay",
                "source_id": str(hit.get("id")),
                "page_url": hit.get("pageURL"),
                "file_url": pick["url"],
                "license": "Pixabay Content License",
                "license_url": "https://pixabay.com/service/terms/",
                "author": hit.get("user"),
            }
    return None


def _download(url, dest):
    tmp = dest + ".part"
    total = 0
    with requests.get(url, headers=UA, stream=True, timeout=TIMEOUT) as r:
        r.raise_for_status()
        cl = int(r.headers.get("content-length") or 0)
        if cl > MAX_BYTES:
            raise RuntimeError(f"clip is {cl // 1048576} MB (>300 MB), refusing")
        with open(tmp, "wb") as f:
            for chunk in r.iter_content(1 << 16):
                total += len(chunk)
                if total > MAX_BYTES:
                    raise RuntimeError("clip exceeded 300 MB mid-download")
                f.write(chunk)
    if total < 10_000:
        os.remove(tmp)
        raise RuntimeError(f"download too small ({total} bytes)")
    os.replace(tmp, dest)
    return total


def run(pdir=None, project=None):
    group("footage (stock b-roll)")
    pdir = pdir or project_dir(project)
    plan = load_json(os.path.join(pdir, "plan.json")) or {}
    beats = [b for b in plan.get("beats", []) if b.get("kind") == "broll"]
    if not beats:
        log("no b-roll beats in the plan — nothing to fetch")
        endgroup()
        return

    px_key = os.environ.get("PEXELS_API_KEY", "").strip()
    pb_key = os.environ.get("PIXABAY_API_KEY", "").strip()
    if not px_key and not pb_key:
        warn("no PEXELS_API_KEY / PIXABAY_API_KEY set — all b-roll beats will "
             "use placeholder cards (add secrets: PEXELS_API_KEY, "
             "PIXABAY_API_KEY)")

    size = plan.get("size", DEFAULT_SIZE)
    portrait = size[1] >= size[0]
    fdir = os.path.join(pdir, "footage")
    os.makedirs(fdir, exist_ok=True)
    lic_path = os.path.join(pdir, "licenses.jsonl")

    existing = set()
    if os.path.isfile(lic_path):
        with open(lic_path, encoding="utf-8") as f:
            for line in f:
                try:
                    existing.add(json.loads(line).get("beat"))
                except json.JSONDecodeError:
                    pass

    fetched = skipped = failed = 0
    for beat in beats:
        bid = beat["id"]
        dest = os.path.join(fdir, f"{bid}.mp4")
        if os.path.isfile(dest) and os.path.getsize(dest) > 10_000:
            log(f"  {bid}: already have {os.path.basename(dest)}")
            skipped += 1
            continue
        query = beat.get("query", "")
        meta = None
        if px_key:
            try:
                meta = _fetch_pexels(query, portrait, px_key)
            except Exception as e:
                warn(f"  {bid}: pexels search failed ({e.__class__.__name__}: {e})")
        if meta is None and pb_key:
            try:
                meta = _fetch_pixabay(query, pb_key)
            except Exception as e:
                warn(f"  {bid}: pixabay search failed ({e.__class__.__name__}: {e})")
        if meta is None:
            warn(f"  {bid}: no clip found for {query!r} — placeholder will be used")
            failed += 1
            continue
        try:
            nbytes = _download(meta["file_url"], dest)
        except Exception as e:
            warn(f"  {bid}: download failed ({e}) — placeholder will be used")
            failed += 1
            continue

        rec = {"beat": bid, "query": query, "retrieved_at": _now(), **meta}
        with open(lic_path, "a", encoding="utf-8") as f:
            f.write(json.dumps(rec, ensure_ascii=False) + "\n")
        fetched += 1
        log(f"  {bid}: {meta['source']} #{meta['source_id']} "
            f"({nbytes // 1024} KB) [{meta['license']}] -> footage/{bid}.mp4")

    log(f"done: {fetched} fetched, {skipped} cached, {failed} placeholders")
    endgroup()
