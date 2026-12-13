#!/usr/bin/env bash
# Saves running download totals to docs/downloads.json on the "download-stats" branch, which the
# website's Builds page reads. Run on a schedule and by every publish step just before it replaces
# release files (replacing a file sets its GitHub count back to 0).
# Needs GH_TOKEN with contents: write. Several runs at once are fine: a rejected push retries.
set -euo pipefail
BRANCH=download-stats
SCRIPT="$(cd "$(dirname "$0")" && pwd)/download-counts.py"
DIR="$(mktemp -d)"
URL="https://x-access-token:${GH_TOKEN}@github.com/${GITHUB_REPOSITORY}.git"
cd "$DIR"
git init -q
git config user.name "github-actions[bot]"
git config user.email "41898299+github-actions[bot]@users.noreply.github.com"
for attempt in 1 2 3 4 5; do
  if git fetch -q --depth 1 "$URL" "$BRANCH" 2>/dev/null; then
    git checkout -q -B "$BRANCH" FETCH_HEAD
  else
    git checkout -q --orphan "$BRANCH"
    git rm -rqf . 2>/dev/null || true
    printf '# Download counts\n\nWritten by .github/scripts/download-counts.sh on the app branch; read by docs/builds.html. Do not edit or merge.\n' > README.md
  fi
  python3 -I "$SCRIPT" downloads.json
  git add -A
  git commit -qm "Download counts $(date -u '+%Y-%m-%d %H:%M UTC')" || { echo "No change."; exit 0; }
  if git push -q "$URL" "HEAD:refs/heads/$BRANCH"; then exit 0; fi
  echo "Push rejected (another run saved first); trying again."
  sleep $((attempt * 5))
done
echo "::warning::Couldn't save download counts after 5 tries."
