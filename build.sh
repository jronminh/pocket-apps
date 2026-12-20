#!/bin/bash
# Build the three independent APKs. Run from Linux or WSL.
set -euo pipefail
root=$(cd "$(dirname "$0")" && pwd)
keys=$(realpath -e "${KEYS:?set KEYS to the directory containing the three signing keys}")
TOOLS=$(realpath -e "${TOOLS:?set TOOLS to the directory containing aapt2, d8.jar and android.jar}")
export TOOLS
out="$root/out"

# Check the whole set first. An update must use the original signing key.
for name in dashboard shortcuts browser; do
    if [[ ! -s "$keys/$name.keystore" ]]; then
        echo "Missing $name.keystore in KEYS. See README.md for first builds." >&2
        exit 1
    fi
done
mkdir -p "$out"
for app in dashboard hotspot browser; do
    name=$app
    if [[ $app == hotspot ]]; then name=shortcuts; fi
    KEY="$keys/$name.keystore" bash "$root/$app/build.sh" "$out/$app.apk"
done
