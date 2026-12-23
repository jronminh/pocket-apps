#!/bin/bash
# TOOLS=DIR KEY=KEYSTORE NDK=NDKDIR PYTHON=PACKAGE build.sh OUT.apk
# TOOLS holds aapt2, d8.jar and android.jar. PYTHON is the Android package from
# https://www.python.org/ftp/python/3.14.11/python-3.14.11-aarch64-linux-android.tar.gz
# Keep the key for future updates.
set -euo pipefail
VERSION=3.14.11
SHA256=7d4ee7897a964d7045a4f0938d19491583a5e747165d69ad25dfa038189e8ab4
OUT=$(realpath -m "${1:?output apk}")
KEY=$(realpath -m "${KEY:?keystore}")
TOOLS=$(realpath "${TOOLS:?tool folder}")
NDK=$(realpath "${NDK:?NDK folder}")
PYTHON=$(realpath "${PYTHON:?Python package}")
cd "$(dirname "$0")"
W=$(mktemp -d)
trap 'rm -rf "$W"' EXIT

echo "$SHA256  $PYTHON" | sha256sum -c --quiet
mkdir -p "$W/python" "$W/assets" "$W/lib/arm64-v8a" "$(dirname "$OUT")"
tar -xzf "$PYTHON" -C "$W/python" ./prefix
PREFIX=$W/python/prefix

# The standard library, without tests, desktop windows and pip.
python3 -I - "$PREFIX/lib" "$W/assets" "$VERSION" <<'PY'
from pathlib import Path
import hashlib
import re
import sys
import zipfile

lib, assets, version = Path(sys.argv[1]), Path(sys.argv[2]), sys.argv[3]
home = lib / "python3.14"
skip_folders = {"test", "idlelib", "tkinter", "turtledemo", "ensurepip", "__pycache__"}
skip_modules = re.compile(r"(_test|_ctypes_test|_xxtestfuzz|xxlimited|xxsubtype)")
with zipfile.ZipFile(assets / "python.zip", "w", zipfile.ZIP_DEFLATED) as out:
    for path in sorted(p for p in home.rglob("*") if p.is_file()):
        parts = path.relative_to(home).parts
        if parts[0] in skip_folders or "__pycache__" in parts:
            continue
        if parts[0] == "lib-dynload" and skip_modules.match(parts[1]):
            continue
        entry = zipfile.ZipInfo(path.relative_to(lib.parent).as_posix())
        out.writestr(entry, path.read_bytes(), zipfile.ZIP_DEFLATED)
digest = hashlib.sha256((assets / "python.zip").read_bytes()).hexdigest()
(assets / "python.id").write_text(f"{version}-{digest[:16]}")
PY

VENDOR=../terminal/vendor
EMULATOR=$VENDOR/terminal-emulator/main
VIEW=$VENDOR/terminal-view/main
"$TOOLS/aapt2" compile --dir res -o "$W/res.zip"
"$TOOLS/aapt2" compile --dir "$VIEW/res" -o "$W/view-res.zip"
"$TOOLS/aapt2" link -I "$TOOLS/android.jar" --manifest AndroidManifest.xml -A "$W/assets" \
    --java "$W/gen" --extra-packages com.termux.view -o "$W/app.apk" "$W/res.zip" "$W/view-res.zip"

find src ../terminal/stub "$EMULATOR/java" "$VIEW/java" "$W/gen" -name '*.java' -print0 |
    xargs -0 javac --release 8 -Xlint:-options -cp "$TOOLS/android.jar" -d "$W/classes"
find "$W/classes/local" "$W/classes/com" -name '*.class' -print0 |
    xargs -0 java -cp "$TOOLS/d8.jar" com.android.tools.r8.D8 --release --min-api 29 \
        --lib "$TOOLS/android.jar" --output "$W"

CC=$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android29-clang
"$CC" -shared -fPIC -O2 -s -Wl,-z,max-page-size=16384 \
    "$EMULATOR/jni/termux.c" -o "$W/lib/arm64-v8a/libtermux.so"
"$CC" -Wall -Wextra -Wno-unused-parameter -O2 -s -I"$PREFIX/include/python3.14" python.c \
    -L"$PREFIX/lib" -lpython3.14 -Wl,-z,max-page-size=16384 -Wl,-rpath,'$ORIGIN' \
    -o "$W/lib/arm64-v8a/libpython_main.so"
for name in libpython3.14 libssl_python libcrypto_python libsqlite3_python; do
    cp "$PREFIX/lib/$name.so" "$W/lib/arm64-v8a/"
done

python3 -I - "$W" "$VENDOR" "$PREFIX/lib/python3.14/LICENSE.txt" <<'PY'
from pathlib import Path
import sys
import zipfile

work, vendor, python_license = map(Path, sys.argv[1:])
with zipfile.ZipFile(work / "app.apk", "a", zipfile.ZIP_DEFLATED) as apk:
    apk.write(work / "classes.dex", "classes.dex")
    for path in sorted((work / "lib").rglob("*.so")):
        apk.write(path, path.relative_to(work).as_posix())
    for name in ("LICENSE-APACHE-2.0", "TERMUX-LICENSE.md"):
        apk.write(vendor / name, "META-INF/" + name)
    apk.write(python_license, "META-INF/PYTHON-LICENSE.txt")
PY

if [ ! -e "$KEY" ]; then
    (umask 077
     keytool -genkeypair -keystore "$KEY" -storepass android -keypass android -alias pyrunner \
         -keyalg RSA -keysize 2048 -validity 10000 -dname CN=pyrunner)
fi
jarsigner -keystore "$KEY" -storepass android "$W/app.apk" pyrunner > /dev/null
cp "$W/app.apk" "$OUT"
echo "built $OUT ($(wc -c < "$OUT") bytes)"
