#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
[ -f scripts/ui_patch_00.txt ] || exit 0
cat scripts/ui_patch_00.txt scripts/ui_patch_01.txt scripts/ui_patch_02.txt scripts/ui_patch_03.txt > app/src/main/java/com/onememu/app/EmulatorActivity.kt
echo "605871f0cf93449e9ea923d8ba44f7d0058090bc0162681a28dd2a021b4ac00f  app/src/main/java/com/onememu/app/EmulatorActivity.kt" | sha256sum -c -
git config user.name "Freebuff"
git config user.email "freebuff@users.noreply.github.com"
git add app/src/main/java/com/onememu/app/EmulatorActivity.kt
git rm -q scripts/ui_patch.sh scripts/ui_patch_00.txt scripts/ui_patch_01.txt scripts/ui_patch_02.txt scripts/ui_patch_03.txt
git show HEAD:scripts/fetch-cores.sh > scripts/fetch-cores.sh
git add scripts/fetch-cores.sh
git commit -m "Redesign mobile UI and game menu"
git push origin "HEAD:main"
