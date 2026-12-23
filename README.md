# Pocket Apps

Small, simple Android apps in plain Java. Each one installs on its own and does
one job, without Gradle, Google Play services or root.

| App | What it does | Android |
| --- | --- | --- |
| [Dashboard](dashboard/) | Mobile speed, data use and four app shortcuts. Can be the home screen. | 10+ |
| [Hotspot](hotspot/) | One tap to the system page for hotspot and USB tethering. | 8+ |
| [Browser](browser/) | Web links, search and downloads on the system WebView. | 10+ |
| [Terminal](terminal/) | One terminal session with a shell or a command you choose. | 10+, 64-bit ARM |
| [PyRunner](pyrunner/) | Runs a Python script saved on the phone in a terminal. | 10+, 64-bit ARM |
| [LAN Share](lanshare/) | Sends files and texts between phones on the same Wi-Fi or hotspot. | 10+ |

## Install

1. Download an APK from the [latest release](https://github.com/jronminh/pocket-apps/releases/latest).
2. Open it on the phone and allow installs from that source when Android asks.

Play Protect may say that it does not know an app. The apps target Android 15
and run on the versions listed above. `SHA256SUMS` in each release lists the file checksums.

Install newer releases over the old ones to keep settings.

## More

- How to use each app: [Dashboard](dashboard/README.md),
  [Hotspot](hotspot/README.md), [Browser](browser/README.md),
  [Terminal](terminal/README.md), [PyRunner](pyrunner/README.md),
  [LAN Share](lanshare/README.md)
- [Build and sign the APKs](docs/building.md)
- [What was tested, and on which phones](docs/testing.md)

These are personal apps, shared as they are.

## License

[GPL-3.0-only](LICENSE). Terminal includes Termux's terminal libraries under the
[Apache License 2.0](terminal/vendor/README.md), and so does PyRunner. PyRunner also
includes [Python](https://docs.python.org/3/license.html) under its own license.
