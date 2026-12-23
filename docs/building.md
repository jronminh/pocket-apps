# Building

Run every command from the repository root.

## Set up on Linux or WSL

Use Bash, Python 3, a JDK and Android SDK tools. The tested setup used JDK 21,
Build Tools 35.0.1, Platform 35 and NDK r27c. Set `TOOLS` to a directory
containing `aapt2`, `d8.jar`, `android.jar` and `apksigner.jar`, which only
LAN Share needs. For a standard SDK installation these can be symlinks. Set `NDK` to the NDK directory, which only
Terminal and PyRunner need. Set `PYTHON` to the Python package for Android, about
22 MB, which only PyRunner needs. Its build script checks the file's SHA-256.

```sh
export TOOLS="$HOME/.local/share/hotspot-apps/tools"
export KEYS="$HOME/.local/share/hotspot-apps/keys"
export NDK="$ANDROID_HOME/ndk/27.2.12479018"
export PYTHON="$HOME/.local/share/hotspot-apps/python-3.14.11-aarch64-linux-android.tar.gz"
mkdir -p "$TOOLS" "$KEYS" out
ln -s "$ANDROID_HOME/build-tools/35.0.1/aapt2" "$TOOLS/aapt2"
ln -s "$ANDROID_HOME/build-tools/35.0.1/lib/d8.jar" "$TOOLS/d8.jar"
ln -s "$ANDROID_HOME/build-tools/35.0.1/lib/apksigner.jar" "$TOOLS/apksigner.jar"
ln -s "$ANDROID_HOME/platforms/android-35/android.jar" "$TOOLS/android.jar"
curl -fL -o "$PYTHON" "https://www.python.org/ftp/python/3.14.11/$(basename "$PYTHON")"
```

## Build

**For an update**, point `KEYS` at the original directory containing
`dashboard.keystore`, `shortcuts.keystore`, `browser.keystore`,
`term.keystore`, `pyrunner.keystore` and `lanshare.keystore`.
Hotspot keeps its original package, alias and key filename.

```sh
bash build.sh
python3 tools/check.py
bash lanshare/test.sh
```

**For a first personal build**, run the individual commands below once.
Each app script creates its key if missing, using the development password
`android`. Check the paths before running them. Keep the keys private and
backed up. A new key cannot update an installed copy signed by a different key.

```sh
KEY="$KEYS/dashboard.keystore" bash dashboard/build.sh out/dashboard.apk
KEY="$KEYS/shortcuts.keystore" bash hotspot/build.sh out/hotspot.apk
KEY="$KEYS/browser.keystore" bash browser/build.sh out/browser.apk
KEY="$KEYS/term.keystore" bash terminal/build.sh out/terminal.apk
KEY="$KEYS/pyrunner.keystore" bash pyrunner/build.sh out/pyrunner.apk
KEY="$KEYS/lanshare.keystore" bash lanshare/build.sh out/lanshare.apk
```

Subsequent builds can use the root script, which checks for all six keys
before building. The APKs in `out/` are for direct installation.
The build and check commands do not access a phone.

## Automatic builds and releases

[GitHub Actions](../.github/workflows/build.yml) runs the same build and check on
every push with throwaway keys. Pushing a date tag such as `2026.12.23` signs
with the original keys, compares them with [signers.txt](../tools/signers.txt)
and publishes a release. It reads each keystore, encoded as base64, from the
repository secrets `DASHBOARD_KEYSTORE`, `SHORTCUTS_KEYSTORE`,
`BROWSER_KEYSTORE`, `TERM_KEYSTORE`, `PYRUNNER_KEYSTORE`
and `LANSHARE_KEYSTORE`, and stops if one is missing.

## Install and test

List connected devices first. Run only the install commands you want on the
selected test phone. Installing does not choose the default Home or browser.

```sh
adb devices
adb -s "$DEVICE" install -r out/dashboard.apk
adb -s "$DEVICE" install -r out/hotspot.apk
adb -s "$DEVICE" install -r out/browser.apk
adb -s "$DEVICE" install -r out/terminal.apk
adb -s "$DEVICE" install -r out/pyrunner.apk
adb -s "$DEVICE" install -r out/lanshare.apk
```

See [device checks](testing.md) for the test scope, known limits and
how to repeat the checks.
