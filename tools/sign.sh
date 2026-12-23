#!/bin/bash
# KEY=KEYSTORE TOOLS=DIR sign.sh IN.apk ALIAS OUT.apk
# Used by each app's build.sh. TOOLS holds apksigner.jar. Android 11 and later need a v2 or
# newer signature for targetSdk 30 and up. The v1 signature is for tools/check.py and Android 8.
# The keystore is created when missing; keep it: an update must be signed with the same key.
set -euo pipefail
IN=$1 ALIAS=$2 OUT=$3
if [ ! -e "$KEY" ]; then
    (umask 077
     keytool -genkeypair -keystore "$KEY" -storepass android -keypass android -alias "$ALIAS" \
         -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=$ALIAS")
fi
python3 -I - "$IN" "$IN.aligned" <<'PY'
# Uncompressed entries start at a multiple of 4, and the resource table is uncompressed,
# as Android 11 and later require.
import sys, zipfile
with zipfile.ZipFile(sys.argv[1]) as a, zipfile.ZipFile(sys.argv[2], "w") as b:
    for i in a.infolist():
        n = zipfile.ZipInfo(i.filename, (1980, 1, 1, 0, 0, 0)); n.compress_type = i.compress_type
        if i.filename == "resources.arsc": n.compress_type = zipfile.ZIP_STORED
        if n.compress_type == zipfile.ZIP_STORED: n.extra = b"\0" * (-(b.fp.tell() + 30 + len(i.filename)) % 4)
        b.writestr(n, a.read(i.filename))
PY
mkdir -p "$(dirname "$OUT")"
java -jar "$TOOLS/apksigner.jar" sign --ks "$KEY" --ks-pass pass:android --ks-key-alias "$ALIAS" \
    --v1-signing-enabled true --v2-signing-enabled true --out "$OUT" "$IN.aligned"
rm -f "$OUT.idsig"
echo "built $OUT ($(wc -c < "$OUT") bytes)"
