#!/bin/bash
# TOOLS=DIR KEY=KEYSTORE NDK=NDKDIR build.sh OUT.apk
# TOOLS holds aapt2, d8.jar and android.jar. Keep the key for future updates.
set -euo pipefail
OUT=$(realpath -m "${1:?output apk}")
KEY=$(realpath -m "${KEY:?keystore}")
TOOLS=$(realpath "${TOOLS:?tool folder}")
NDK=$(realpath "${NDK:?NDK folder}")
cd "$(dirname "$0")"
W=$(mktemp -d)
trap 'rm -rf "$W"' EXIT

EMULATOR=vendor/terminal-emulator/main
VIEW=vendor/terminal-view/main
"$TOOLS/aapt2" compile --dir res -o "$W/res.zip"
"$TOOLS/aapt2" compile --dir "$VIEW/res" -o "$W/view-res.zip"
"$TOOLS/aapt2" link -I "$TOOLS/android.jar" --manifest AndroidManifest.xml \
    --java "$W/gen" --extra-packages com.termux.view -o "$W/app.apk" "$W/res.zip" "$W/view-res.zip"

find src stub "$EMULATOR/java" "$VIEW/java" "$W/gen" -name '*.java' -print0 |
    xargs -0 javac --release 8 -Xlint:-options -cp "$TOOLS/android.jar" -d "$W/classes"
find "$W/classes/local" "$W/classes/com" -name '*.class' -print0 |
    xargs -0 java -cp "$TOOLS/d8.jar" com.android.tools.r8.D8 --release --min-api 29 \
        --lib "$TOOLS/android.jar" --output "$W"

mkdir -p "$W/lib/arm64-v8a"
"$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android29-clang" \
    -shared -fPIC -O2 -s -Wl,-z,max-page-size=16384 \
    "$EMULATOR/jni/termux.c" -o "$W/lib/arm64-v8a/libtermux.so"

python3 - "$W" <<'PY'
from pathlib import Path
import sys
import zipfile

work = Path(sys.argv[1])
with zipfile.ZipFile(work / "app.apk", "a", zipfile.ZIP_DEFLATED) as apk:
    for name in ("classes.dex", "lib/arm64-v8a/libtermux.so"):
        apk.write(work / name, name)
    for name in ("LICENSE-APACHE-2.0", "TERMUX-LICENSE.md"):
        apk.write(Path("vendor") / name, "META-INF/" + name)
PY

if [ ! -e "$KEY" ]; then
    (umask 077
     keytool -genkeypair -keystore "$KEY" -storepass android -keypass android -alias term \
         -keyalg RSA -keysize 2048 -validity 10000 -dname CN=term)
fi
jarsigner -keystore "$KEY" -storepass android "$W/app.apk" term > /dev/null
cp "$W/app.apk" "$OUT"
echo "built $OUT ($(wc -c < "$OUT") bytes)"
