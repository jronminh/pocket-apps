#!/bin/bash
# TOOLS=DIR KEY=KEYSTORE build.sh OUT.apk
# TOOLS holds aapt2, d8.jar and android.jar. The keystore is created when missing;
# keep it: an update must be signed with the same key.
# targetSdk is 29, so the v1 signature made by jarsigner is enough.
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
jarsigner -keystore "$KEY" -storepass android "$W/app.apk" lanshare > /dev/null
mkdir -p "$(dirname "$OUT")"
cp "$W/app.apk" "$OUT"
echo "built $OUT ($(wc -c < "$OUT") bytes)"
