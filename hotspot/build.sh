#!/bin/bash
# build.sh -- build the one-icon shortcut app on Linux.
#   TOOLS=DIR KEY=KEYSTORE build.sh OUT.apk
# DIR holds aapt2, d8.jar and android.jar. The keystore is created when missing;
# keep it: an update must be signed with the same key.
# targetSdk is 29, so the v1 signature made by jarsigner is enough.
set -eu
OUT=$(realpath -m "${1:?output apk}"); KEY=$(realpath -m "${KEY:?keystore}"); TOOLS=${TOOLS:?tool folder}
cd "$(dirname "$0")"
W=$(mktemp -d); trap 'rm -rf "$W"' EXIT
"$TOOLS/aapt2" compile --dir res -o "$W/res.zip"
"$TOOLS/aapt2" link -I "$TOOLS/android.jar" --manifest AndroidManifest.xml -o "$W/app.apk" "$W/res.zip"
javac --release 8 -cp "$TOOLS/android.jar" -d "$W/classes" Sharing.java
java -cp "$TOOLS/d8.jar" com.android.tools.r8.D8 --release --min-api 26 --lib "$TOOLS/android.jar" --output "$W" "$W"/classes/local/shortcuts/*.class
(cd "$W" && python3 -c "import zipfile; zipfile.ZipFile('app.apk','a').write('classes.dex')")
[ -f "$KEY" ] || keytool -genkeypair -keystore "$KEY" -storepass android -keypass android -alias shortcuts \
    -keyalg RSA -keysize 2048 -validity 10000 -dname CN=shortcuts
jarsigner -keystore "$KEY" -storepass android "$W/app.apk" shortcuts > /dev/null
cp "$W/app.apk" "$OUT"
echo "built $OUT"
