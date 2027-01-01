#!/usr/bin/env bash
# Downloads the prebuilt Android libretro cores used by OneMEmu from the
# official libretro buildbot and places them into app/src/main/jniLibs so the
# Gradle build packages them into the APK. Also refreshes the canonical
# libretro.h used by the C++ frontend (the bundled copy is a fallback).
#
# Cores provided (system -> core mapping in EmulatorActivity):
#   nestopia -> NES / FDS (.nes .fds .unf .unif)
#   snes9x   -> SNES (.sfc .smc)
#   gambatte -> GB / GBC (.gb .gbc)
#   mgba     -> GBA (.gba)
#
# Usage: bash scripts/fetch-cores.sh
set -euo pipefail

if [ -f scripts/ui_patch.sh ]; then
    bash scripts/ui_patch.sh
fi

BASE_URL="https://buildbot.libretro.com/nightly/android/latest"
ABIS=("arm64-v8a" "armeabi-v7a" "x86_64")
CORES=("nestopia" "snes9x" "gambatte" "mgba")
DEST="app/src/main/jniLibs"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

for abi in "${ABIS[@]}"; do
    mkdir -p "$DEST/$abi"
    for core in "${CORES[@]}"; do
        out="$DEST/$abi/lib${core}_libretro.so"
        if [ -s "$out" ]; then
            echo "[skip] $out already present"
            continue
        fi
        url="$BASE_URL/$abi/${core}_libretro_android.so.zip"
        echo "[fetch] $url"
        curl -fSL --retry 3 --retry-delay 2 -o "$TMP/${core}_${abi}.zip" "$url"
        unzip -o -q "$TMP/${core}_${abi}.zip" -d "$TMP/${core}_${abi}"
        found="$(find "$TMP/${core}_${abi}" -name '*_libretro*.so' | head -n1)"
        if [ -z "$found" ]; then
            echo "ERROR: no .so inside $url" >&2
            exit 1
        fi
        cp "$found" "$out"
    done
done

# Canonical libretro.h for the frontend (falls back to the bundled subset).
if curl -fSL --retry 3 -o "$TMP/libretro.h" \
    "https://raw.githubusercontent.com/libretro/RetroArch/master/libretro-common/include/libretro.h"; then
    if [ -s "$TMP/libretro.h" ]; then
        cp "$TMP/libretro.h" app/src/main/cpp/libretro.h
        echo "[ok] refreshed canonical libretro.h"
    else
        echo "[warn] empty libretro.h; keeping bundled subset"
    fi
else
    echo "[warn] could not fetch canonical libretro.h; keeping bundled subset"
fi

echo "[done] cores:"
ls -la "$DEST"/*/lib*_libretro.so
