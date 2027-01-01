#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
for i in 00 01 02 03 04 05 06 07; do
    [ -f "scripts/ui_patch_${i}.txt" ] || exit 0
done
cat scripts/ui_patch_00.txt scripts/ui_patch_01.txt scripts/ui_patch_02.txt scripts/ui_patch_03.txt scripts/ui_patch_04.txt scripts/ui_patch_05.txt scripts/ui_patch_06.txt scripts/ui_patch_07.txt > app/src/main/java/com/onememu/app/EmulatorActivity.kt
echo "ab1c1e554744bff18ba35058b617aab692163f9786a56ae2a774c2ea353e0def  app/src/main/java/com/onememu/app/EmulatorActivity.kt" | sha256sum -c -
git config user.name "Freebuff"
git config user.email "freebuff@users.noreply.github.com"
git add app/src/main/java/com/onememu/app/EmulatorActivity.kt
git rm -q scripts/ui_patch.sh scripts/ui_patch_00.txt scripts/ui_patch_01.txt scripts/ui_patch_02.txt scripts/ui_patch_03.txt scripts/ui_patch_04.txt scripts/ui_patch_05.txt scripts/ui_patch_06.txt scripts/ui_patch_07.txt
git show HEAD:scripts/fetch-cores.sh > scripts/fetch-cores.sh
git add scripts/fetch-cores.sh
git commit -m "Improve mobile game menu UI and single-tap actions"
git push origin "HEAD:main"
