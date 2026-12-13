#!/usr/bin/env python3
"""Keep running download totals for every WygTV app.

GitHub counts downloads per release file, but the count starts again at 0 whenever a
file is replaced (the beta, WygOTA, WygTVorg, WygIPTV and desktop builds replace their
files on every build). So each run remembers every file it has seen by its GitHub id;
when a file is gone (replaced or deleted) its last count moves into "retired" for its
app, and the total is retired + the files there now.

Usage: download-counts.py <downloads.json>   (read, updated in place)
Needs GITHUB_REPOSITORY and GH_TOKEN (or GITHUB_TOKEN) in the environment.
Only installable files count (.apk, .deb, .exe, .AppImage, .dmg, .ipa, .wgt), never
version files, and never test builds. In-app updates download the same files, so
they are counted too.
"""
import json, os, re, sys, urllib.request
from datetime import datetime, timedelta, timezone

# app id -> name shown on the website
APPS = {
    "wygtv": "WygTV for Android TV & Fire TV",
    "wygtv-beta": "WygTV Beta",
    "wygota": "WygOTA",
    "wygtvorg": "WygTVorg",
    "wygfreetv": "WygFreeTv",
    "wygdesktop": "WygDesktop (Windows & Ubuntu)",
    "wygtv-mac": "WygTV-Mac",
    "wygtv-ios": "WygTV for iPhone & iPad",
}
FILES = re.compile(r"\.(apk|deb|exe|appimage|dmg|ipa|wgt)$", re.I)
KEEP_DAYS = 400
RENAMED = {"wygiptv": "wygfreetv"}  # old app id -> new
# Apps that publish from their own repository: every installable file there belongs to that app.
# If one can't be read, its last counts are kept.
OTHER_REPOS = {"wyglaf01/WygFreeTv": "wygfreetv"}


def app_of(tag, name):
    """Which app a release file belongs to, or None if it isn't counted."""
    if not FILES.search(name) or tag.endswith("-test"):
        return None
    if tag.startswith("wygtv-v") or tag in ("wygtv-latest", "androidtv"):
        return "wygtv"
    if tag == "wygtv-beta":
        return "wygtv-beta"
    if tag.startswith("wygota"):
        return "wygota"
    if tag.startswith("wygtvorg"):
        return "wygtvorg"
    if tag.startswith(("wygiptv", "wygfreetv")):
        return "wygfreetv"
    if tag.startswith("wygdesktop"):
        return "wygtv-mac" if name.lower().endswith(".dmg") else "wygdesktop"
    if tag.startswith("wygtv-ios"):
        return "wygtv-ios"
    return None


def releases(repo, token):
    """All releases of a repository. Any error stops: never guess."""
    out, page = [], 1
    while True:
        req = urllib.request.Request(
            f"https://api.github.com/repos/{repo}/releases?per_page=100&page={page}",
            headers={"Accept": "application/vnd.github+json", "Authorization": f"Bearer {token}",
                     "User-Agent": "wygtv-download-counts"})
        with urllib.request.urlopen(req, timeout=60) as r:
            batch = json.load(r)
        out += batch
        if len(batch) < 100:
            return out
        page += 1


def main(path):
    repo = os.environ["GITHUB_REPOSITORY"]
    token = os.environ.get("GH_TOKEN") or os.environ["GITHUB_TOKEN"]
    now = datetime.now(timezone.utc)
    try:
        with open(path) as f:
            state = json.load(f)
    except FileNotFoundError:
        state = {}
    state.setdefault("since", now.strftime("%Y-%m-%dT%H:%M:%SZ"))
    retired = state.setdefault("retired", {})
    for old, new in RENAMED.items():
        if old in retired:
            retired[new] = retired.get(new, 0) + retired.pop(old)
    seen = state.get("files", {})
    for f in seen.values():
        f["app"] = RENAMED.get(f["app"], f["app"])
        f.setdefault("repo", repo)
        if f["repo"] == "wyglaf01/WygIPTV":
            f["repo"] = "wyglaf01/WygFreeTv"

    files = {}

    def add(rel_repo, rel, app):
        for a in rel.get("assets", []):
            if app and FILES.search(a["name"]):
                old = seen.get(str(a["id"]), {}).get("count", 0)
                files[str(a["id"])] = {"app": app, "repo": rel_repo, "tag": rel["tag_name"], "name": a["name"],
                                       "count": max(a["download_count"], old)}

    for rel in releases(repo, token):
        if not rel.get("draft"):
            for a in rel.get("assets", []):
                add(repo, {"tag_name": rel["tag_name"], "assets": [a]}, app_of(rel["tag_name"], a["name"]))
    for other, app in OTHER_REPOS.items():
        try:
            for rel in releases(other, token):
                if not rel.get("draft"):
                    add(other, rel, app)
        except Exception as e:  # can't read it now: keep its files as they were, don't count them as gone
            print(f"::warning::Couldn't read releases of {other}: {e}")
            files.update({fid: f for fid, f in seen.items() if f["repo"] == other})
    for fid, f in seen.items():  # replaced or deleted since the last run: keep what it had
        if fid not in files:
            retired[f["app"]] = retired.get(f["app"], 0) + f["count"]

    totals = {app: retired.get(app, 0) for app in APPS}
    for f in files.values():
        totals[f["app"]] = totals.get(f["app"], 0) + f["count"]

    history = state.get("history", {})
    for day in history.values():
        for old, new in RENAMED.items():
            if old in day:
                day[new] = day.get(new, 0) + day.pop(old)
    history[now.strftime("%Y-%m-%d")] = totals
    cutoff = (now - timedelta(days=KEEP_DAYS)).strftime("%Y-%m-%d")
    history = {d: v for d, v in sorted(history.items()) if d >= cutoff}

    week_ago = (now - timedelta(days=7)).strftime("%Y-%m-%d")
    base = next((v for d, v in sorted(history.items(), reverse=True) if d <= week_ago), None) \
        or history[min(history)]
    state.update({
        "updated": now.strftime("%Y-%m-%dT%H:%M:%SZ"),
        "apps": [{"id": app, "name": name, "total": totals.get(app, 0),
                  "last7days": totals.get(app, 0) - base.get(app, 0)} for app, name in APPS.items()],
        "total": sum(totals.values()),
        "retired": retired,
        "history": history,
        "files": dict(sorted(files.items(), key=lambda kv: int(kv[0]))),
    })
    with open(path, "w") as f:
        json.dump(state, f, indent=1, ensure_ascii=False)
        f.write("\n")
    print(f"Total downloads: {state['total']}")
    for a in state["apps"]:
        print(f"  {a['name']}: {a['total']} (+{a['last7days']} in 7 days)")


if __name__ == "__main__":
    main(sys.argv[1])
