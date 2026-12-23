# PyRunner: decisions and state

Runs a Python script saved on the phone and shows it in a terminal. Labels:
[M] measured, [R] read in a source, [I] inferred.

## Decisions (owner, 2026-12-23)

| Decision | Why |
| --- | --- |
| Standard Python and its standard library only. No pip, no added modules | Owner |
| The script runs in place, with its own folder as the working directory | Owner. Sibling imports and `open("out.txt", "w")` behave as on a computer |
| Permissions: read storage, write storage, Internet | Owner agreed to all three. Internet is for `urllib`, `http` and `socket` |
| Java interface, small C program for Python. The code is new; no history from the old repository | Owner approved the plan for pass 1 |
| Tested on the LG G8, not on the S21 FE | The S21 FE is the stable hotspot |

## Design (Claude, open to change)

| Choice | Why |
| --- | --- |
| Python 3.14.11 for `aarch64-linux-android` from python.org, pinned by SHA-256 in `build.sh` | Stable download. The hash matches the release page [M] |
| `python.c` calls `Py_BytesMain`; built as `lib/arm64-v8a/libpython_main.so`, run from `nativeLibraryDir` | The package has no executable [M]. An app targeting 29+ may not `execve` its own data. `Py_BytesMain` is the normal `python` command line |
| `libpython3.14.so`, `libssl_python.so`, `libcrypto_python.so`, `libsqlite3_python.so` in `lib/`; standard library in an asset | The installer extracts only `lib*.so`. Extension modules may be loaded from app data |
| Runtime in `files/python/ID`, where ID names the asset contents. Extract to a temporary folder, rename, then remove other IDs | The old app never replaced its runtime. An interrupted extraction must not count as done |
| `SSL_CERT_FILE` points to a PEM file written from the system entries of `AndroidCAStore` | OpenSSL cannot use Android's certificate folder [I] |
| Terminal code from `../terminal/vendor`, unchanged | Same pty, colours and keyboard as Terminal |
| minSdk 29, targetSdk 29, `requestLegacyExternalStorage`, v1 signature, arm64 only | Plain paths to shared storage; same build style as the other apps |
| Package `local.pyrunner`, versionCode 2 | The old app set no version code |

`print()` goes to logcat only when `sys.executable` is empty
(`_android_support.py` [R]), so a normal command line keeps it on the terminal.

## Pass 1

Open the app, pick a `.py` file, see it run. Appetite: at most two rounds of
fixes on the phone, then stop and show the owner.

**Paused on 2026-12-23, before the checks were finished.** The code builds and
starts on the LG G8. No independent review has been completed.

| # | Done check on the LG G8 (Android 14) | Status |
| --- | --- | --- |
| 1 | `print()` shows in the terminal with ANSI colour; `input()` receives typed text | part: a coloured traceback was shown [M]. `print()` colour and `input()` not confirmed |
| 2 | Ctrl+C stops an endless loop with `KeyboardInterrupt` | not run |
| 3 | The script imports a sibling file and writes `ketqua.txt` beside itself | not confirmed: the phone disconnected during the run |
| 4 | `urllib` reads an HTTPS page with certificate checking on | not confirmed, same run |
| 5 | With storage denied, the app does not crash and runs one picked file | pass [M]: it said that it runs a copy, ran it, and showed `ModuleNotFoundError` for the sibling file, as expected |

Still to try: output just before exit is complete (see `python.c`), Run again,
Stop, Back and Home while a script runs, rotation, light theme.

### Continue

1. Download the Python package named at the top of `build.sh`. Set `TOOLS` and
   `NDK` as in [docs/building.md](../docs/building.md), and set `PYTHON` to the package.
2. `KEY=PATH/test.keystore bash pyrunner/build.sh out/pyrunner.apk`. The copy on
   the G8 was signed with a temporary key. With another key, uninstall it first.
3. Copy [test/](test/) to a folder on the phone, one file per `adb push`. A push of
   several files at once left them named `.p`. `t1_all.py` covers checks 1, 3 and 4,
   `t2_loop.py` check 2 and `t3_err.py` an error exit.
4. Have someone other than the author review `python.c`, the activity
   lifecycle and `Script.java`.

## Not in pass 1

- Opening a `.py` file from a file manager. Another app could then start code
  that has storage and network access, so it needs a confirmation step.
- Icon, settings, README, `build.sh` and `tools/check.py` in the root, CI,
  release key and publishing.
- A foreground service. Android may stop a script while the app is in the background.
