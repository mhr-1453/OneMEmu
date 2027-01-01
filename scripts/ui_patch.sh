#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
[ -f scripts/ui_patch_00.txt ] || exit 0
cat scripts/ui_patch_00.txt scripts/ui_patch_01.txt scripts/ui_patch_02.txt scripts/ui_patch_03.txt > app/src/main/java/com/onememu/app/EmulatorActivity.kt
echo "3e08d97866bf59569deec5f56678795ba189d96c1d997b96b9211287b3055aa9  app/src/main/java/com/onememu/app/EmulatorActivity.kt" | sha256sum -c -
git config user.name "Freebuff"
git config user.email "freebuff@users.noreply.github.com"
git add app/src/main/java/com/onememu/app/EmulatorActivity.kt
git rm -q scripts/ui_patch.sh scripts/ui_patch_00.txt scripts/ui_patch_01.txt scripts/ui_patch_02.txt scripts/ui_patch_03.txt
git show HEAD:scripts/fetch-cores.sh > scripts/fetch-cores.sh
git add scripts/fetch-cores.sh
git commit -m "Redesign in-game game menu and improve D-pad focus"
git push origin "HEAD:main"
