#!/usr/bin/env bash
# Replaces one folder on the "screenshots" branch, which holds nothing but pictures.
#   scripts/publish_screenshots.sh <ios|android-phone|android-tablet|desktop-…> <folder with .png files>
set -euo pipefail

name=$1 from=$(cd "$2" && pwd)
compgen -G "$from/*.png" >/dev/null || { echo "no pictures" >&2; exit 1; }
tree=$(mktemp -d)
git fetch -q origin screenshots:refs/remotes/origin/screenshots 2>/dev/null || true
if git rev-parse -q --verify origin/screenshots >/dev/null; then
  git worktree add -q --detach "$tree/w" origin/screenshots
else
  git worktree add -q --detach "$tree/w"
  git -C "$tree/w" checkout -q --orphan screenshots
  git -C "$tree/w" rm -rqf .
fi
rm -rf "${tree:?}/w/$name"
mkdir -p "$tree/w/$name"
cp "$from"/*.png "$tree/w/$name/"
cp "$from"/*.txt "$tree/w/$name/" 2>/dev/null || true
cd "$tree/w"
git add -A
git -c user.name=github-actions -c user.email=41898282+github-actions[bot]@users.noreply.github.com \
  commit -q -m "Screenshots: $name" || exit 0
# Another job may have published its folder in the meantime.
for _ in 1 2 3; do
  git push -q origin HEAD:refs/heads/screenshots && exit 0
  git fetch -q origin screenshots && git -c user.name=github-actions -c user.email=github-actions rebase -q FETCH_HEAD
done
exit 1
