# Pocket Apps

Small, simple Android apps. Install any one on its own. Each uses plain Java
and Android framework widgets, without Gradle, Google Play services or root.

| App | What it does | Package | Minimum Android |
| --- | --- | --- | --- |
| [Dashboard](dashboard/) | Shows mobile speed and data use, with four app shortcuts. Can be the home screen. | `local.dashboard` | 10 |
| [Hotspot](hotspot/) | Opens the system page for hotspot and USB tethering. | `local.shortcuts` | 8 |
| [Browser](browser/) | Opens web links, searches and downloads files using the system WebView. | `local.browser` | 10 |
| [Terminal](terminal/) | Opens one terminal session running a shell or a chosen startup command. | `local.term` | 10 |

Terminal also includes Termux's terminal libraries and a small native library
for 64-bit ARM phones. See its [notes](terminal/NOTES.md).

## Download

Get the APKs from [Releases](https://github.com/jronminh/pocket-apps/releases).
Each app installs on its own. `SHA256SUMS` lists the file checksums.

## Use

Open Dashboard like any other app. To use it as Home, choose it under
Settings → Apps → Default apps → Home app. Keep the system launcher installed.
On the Galaxy S10e it still provides Recents.

- Tap **Add** to assign an app. Hold a card to change it. **All apps** opens
  the launcher list and **No app** clears a card.
- Hold **Month** or **Today** to open Usage access, then allow Dashboard.
  Hold again to edit a quota. Month uses the chosen billing day. Today starts
  at local midnight. **Auto** divides the monthly quota by the number of days
  in the current calendar month, rounded to whole GB with a minimum of 1 GB.
  The rings are indicators. Reaching a limit does not stop traffic.
- Speeds cover mobile traffic across SIMs, including the phone's own traffic.
  The two-second samples feed a roughly 12-second average. Peaks cover up to
  five minutes and reset when the activity starts again. Sampling stops when
  the activity stops. See [Dashboard.java](dashboard/Dashboard.java) and
  [Stats.java](dashboard/Stats.java).

Hotspot requests no permissions. It relies on the tethering page in
`com.android.settings`. Use the system switches to start or stop sharing.

Browser requires a working, up-to-date WebView. Bare hostnames use HTTPS,
local IP addresses use HTTP and search terms go to DuckDuckGo by default.
The homepage does not count as a tab. The tab button appears when the first
page opens. Tap the count to switch or close tabs, or hold it to return to
the homepage. Opening a page there creates a tab. Hold a link
to open it in another tab. Tap the address to edit the full URL.
Tap Share in the address bar or **New tab** at the top of the tab list.
The menu's top row contains Back, Forward and Reload or Stop.
Hold a link to copy its address directly.
Back leaves fullscreen first, then follows page history or closes the tab.
On the homepage, Back returns to the last viewed tab if available.
Closing the last tab with × returns to the homepage and keeps the session.
Back with no tabs or at the start of the only tab exits Browser.
Use **Add** on the homepage or **Pin to homepage** on a page to save up to
eight shortcuts. Hold one to edit, move or remove it.
The homepage uses saved icons or initials and makes no requests to pinned sites.

Open **Settings** from the menu to choose a search engine, theme and browsing
preferences. Tabs share site data and close when the session ends. New installs
keep site data by default. Upgrades from v5 keep **Clear data on exit** on.
When enabled, Browser requests clearing cookies, web storage and cache on
Exit, when Back ends a session and again at fresh launch. Android may kill
the process without a callback. **Clear browsing data** closes all tabs and
starts a new session. Both clearing methods preserve settings and pins,
including their saved URLs and icons.
Downloads remain in the public Download folder. Downloads
can carry cookies across redirects. See [Browser.java](browser/Browser.java).

## Build on Linux or WSL

Use Bash, Python 3, a JDK and Android SDK tools. The tested setup used JDK 21,
Build Tools 35.0.1, Platform 35 and NDK r27c. Set `TOOLS` to a directory containing
`aapt2`, `d8.jar` and `android.jar`. For a standard SDK installation these
can be symlinks. Set `NDK` to the NDK directory, which only Terminal needs.

```sh
export TOOLS="$HOME/.local/share/hotspot-apps/tools"
export KEYS="$HOME/.local/share/hotspot-apps/keys"
export NDK="$ANDROID_HOME/ndk/27.2.12479018"
mkdir -p "$TOOLS" "$KEYS" out
ln -s "$ANDROID_HOME/build-tools/35.0.1/aapt2" "$TOOLS/aapt2"
ln -s "$ANDROID_HOME/build-tools/35.0.1/lib/d8.jar" "$TOOLS/d8.jar"
ln -s "$ANDROID_HOME/platforms/android-35/android.jar" "$TOOLS/android.jar"
```

**For an update**, point `KEYS` at the original directory containing
`dashboard.keystore`, `shortcuts.keystore`, `browser.keystore` and
`term.keystore`.
Hotspot keeps its original package, alias and key filename.

```sh
bash build.sh
python3 tools/check.py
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
```

Subsequent builds can use the root script, which checks for all four keys
before building. The APKs in `out/` are for direct installation.
The build and check commands do not access a phone.

[GitHub Actions](.github/workflows/build.yml) runs the same build and check on
every push with throwaway keys. Pushing a date tag such as `2026.12.23` signs
with the original keys, compares them with [signers.txt](tools/signers.txt)
and publishes a release. It reads each keystore, encoded as base64, from the
repository secrets `DASHBOARD_KEYSTORE`, `SHORTCUTS_KEYSTORE`,
`BROWSER_KEYSTORE` and `TERM_KEYSTORE`, and stops if one is missing.

## Install and test

List connected devices first. Run only the install commands you want on the
selected test phone. Installing does not choose the default Home or browser.

```sh
adb devices
adb -s "$DEVICE" install -r out/dashboard.apk
adb -s "$DEVICE" install -r out/hotspot.apk
adb -s "$DEVICE" install -r out/browser.apk
adb -s "$DEVICE" install -r out/terminal.apk
```

See [device checks](docs/testing.md) for the test scope, known limits and
how to repeat the checks.

## License

Pocket Apps is licensed under the [GNU General Public License, version 3](LICENSE)
(`GPL-3.0-only`).
