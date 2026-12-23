#!/bin/bash
# Build the six independent APKs. Run from Linux or WSL.
set -euo pipefail
root=$(cd "$(dirname "$0")" && pwd)
keys=$(realpath -e "${KEYS:?set KEYS to the directory containing the five signing keys}")
TOOLS=$(realpath -e "${TOOLS:?set TOOLS to the directory containing aapt2, d8.jar, android.jar and apksigner.jar}")
NDK=$(realpath -e "${NDK:?set NDK to the Android NDK directory, used by Terminal and PyRunner}")
PYTHON=$(realpath -e "${PYTHON:?set PYTHON to the Python package named in pyrunner/build.sh}")
export TOOLS NDK PYTHON
out="$root/out"

# Check the whole set first. An update must use the original signing key.
for name in dashboard shortcuts browser term pyrunner; do
    if [[ ! -s "$keys/$name.keystore" ]]; then
        echo "Missing $name.keystore in KEYS. See docs/building.md for first builds." >&2
        exit 1
    fi
done
mkdir -p "$out"
for app in dashboard hotspot browser terminal pyrunner lanshare; do
    name=$app
    if [[ $app == hotspot ]]; then name=shortcuts; fi
    # LAN Share shares the key of Terminal.
    if [[ $app == terminal || $app == lanshare ]]; then name=term; fi
    KEY="$keys/$name.keystore" bash "$root/$app/build.sh" "$out/$app.apk"
done
