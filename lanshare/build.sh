#!/bin/bash
# TOOLS=DIR KEY=KEYSTORE build.sh OUT.apk
# TOOLS holds aapt2, d8.jar, android.jar and apksigner.jar. The keystore is created when missing;
# keep it: an update must be signed with the same key.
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
KEY=$KEY TOOLS=$TOOLS bash ../tools/sign.sh "$W/app.apk" lanshare "$OUT"
