#!/bin/bash
# TOOLS=DIR KEY=KEYSTORE build.sh OUT.apk
# TOOLS holds aapt2, d8.jar, android.jar and apksigner.jar. The keystore is created when missing;
# keep it: an update must be signed with the same key.
# targetSdk is 35, which needs a v2 signature. The v1 signature is for tools/check.py.
set -euo pipefail
OUT=$(realpath -m "${1:?output apk}"); KEY=$(realpath -m "${KEY:?keystore}"); TOOLS=$(realpath "${TOOLS:?tool folder}")
cd "$(dirname "$0")"
W=$(mktemp -d); trap 'rm -rf "$W"' EXIT
"$TOOLS/aapt2" compile --dir res -o "$W/res.zip"
"$TOOLS/aapt2" link -I "$TOOLS/android.jar" --manifest AndroidManifest.xml --java "$W/gen" -o "$W/app.apk" "$W/res.zip"
javac --release 8 -Xlint:-options -encoding UTF-8 -cp "$TOOLS/android.jar" -d "$W/classes" \
    src/local/lanshare/*.java "$W/gen/local/lanshare/R.java"
java -cp "$TOOLS/d8.jar" com.android.tools.r8.D8 --release --min-api 29 --lib "$TOOLS/android.jar" \
    --output "$W" "$W"/classes/local/lanshare/*.class
(cd "$W" && python3 -c "import zipfile; zipfile.ZipFile('app.apk','a',zipfile.ZIP_DEFLATED).write('classes.dex')")
if [ ! -e "$KEY" ]; then
    (umask 077
     keytool -genkeypair -keystore "$KEY" -storepass android -keypass android -alias lanshare \
         -keyalg RSA -keysize 2048 -validity 10000 -dname CN=lanshare)
fi
python3 - "$W/app.apk" "$W/aligned.apk" <<'PY'
# Uncompressed entries start at a multiple of 4, as Android 11 and later require.
import sys, zipfile
with zipfile.ZipFile(sys.argv[1]) as a, zipfile.ZipFile(sys.argv[2], "w") as b:
    for i in a.infolist():
        n = zipfile.ZipInfo(i.filename, (1980, 1, 1, 0, 0, 0)); n.compress_type = i.compress_type
        if i.filename == "resources.arsc": n.compress_type = zipfile.ZIP_STORED
        if n.compress_type == zipfile.ZIP_STORED: n.extra = b"\0" * (-(b.fp.tell() + 30 + len(i.filename)) % 4)
        b.writestr(n, a.read(i.filename))
PY
java -jar "$TOOLS/apksigner.jar" sign --ks "$KEY" --ks-pass pass:android --ks-key-alias lanshare \
    --v1-signing-enabled true --v2-signing-enabled true --out "$W/app.apk" "$W/aligned.apk"
mkdir -p "$(dirname "$OUT")"
cp "$W/app.apk" "$OUT"
echo "built $OUT ($(wc -c < "$OUT") bytes)"
