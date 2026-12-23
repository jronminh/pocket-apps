# PyRunner: decisions and state

Runs a Python script saved on the phone and shows it in a terminal. Labels:
[M] measured, [R] read in a source, [I] inferred.

## Decisions (owner, 2026-12-23)

| Decision | Why |
| --- | --- |
| Standard Python and its standard library only. No pip, no added modules | Owner |
| The script runs in place, with its own folder as the working directory | Owner. Sibling imports and `open("out.txt", "w")` behave as on a computer |
| Permissions: read storage, write storage, Internet, foreground service | Owner agreed to all four. Internet is for `urllib`, `http` and `socket` |
| Java interface, small C program for Python. The code is new; no history from the old repository | Owner approved the plan for pass 1 |
| Tested on the LG G8, not on the S21 FE | The S21 FE is the stable hotspot |

| Icon `>>>`, not the Python logo | Owner. The logo is a trademark |
| Exit in the menu; Back stops a running script, otherwise it closes the app | Owner. The first Back keeps the output on the screen (Claude) |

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
| Package `local.pyrunner`, versionCode 3 | The old app set no version code. Version 2 was only a test build |

`print()` goes to logcat only when `sys.executable` is empty
(`_android_support.py` [R]), so a normal command line keeps it on the terminal.

## Pass 1

Open the app, pick a `.py` file, see it run. Appetite: at most two rounds of
fixes on the phone, then stop and show the owner.

**State on 2026-12-23.** All five checks passed on the LG G8, with the first
build and again with a second one that fixes two faults.

| # | Done check on the LG G8 (Android 14) | Status |
| --- | --- | --- |
| 1 | `print()` shows in the terminal with ANSI colour; `input()` receives typed text | pass [M] |
| 2 | Ctrl+C stops an endless loop with `KeyboardInterrupt` | pass [M], with the ^C key; exit code 130 |
| 3 | The script imports a sibling file and writes `ketqua.txt` beside itself | pass [M] |
| 4 | `urllib` reads an HTTPS page with certificate checking on | pass [M]; self-signed, expired and untrusted-root certificates were refused. A wrong host name was not confirmed: badssl.com timed out |
| 5 | With storage denied, the app does not crash and runs one picked file | pass [M]: it said that it runs a copy, ran it, and showed `ModuleNotFoundError` for the sibling file, as expected |

Also passed [M] with both builds: all 20,000 lines before exit, down to the last
one without a newline; Stop; Run again after Stop; Back ends the script. With the
first build only: Run again while running; Home, rotation and a theme change keep
the script running. The crash buffer stayed empty.

Faults fixed in the second build, both confirmed on the LG G8 [M]:

- Stop left programs started by the script running (`t5_child.py`). Android apps
  ignore SIGHUP and child processes inherit that. `python.c` now restores it.
- The status bar icons were white on the light theme. The theme now sets
  `windowLightStatusBar`.

### Continue

1. Download the Python package named at the top of `build.sh`. Set `TOOLS` and
   `NDK` as in [docs/building.md](../docs/building.md), and set `PYTHON` to the package.
2. `KEY=PATH/test.keystore bash pyrunner/build.sh out/pyrunner.apk`. The copy on
   the G8 was signed with a temporary key. With another key, uninstall it first.
   On ARM64 Debian the second build took 9 to 12 seconds [M], with Debian's `aapt2`
   and clang 19 and the NDK's headers and libraries. That `aapt2` cannot read the
   API 35 `android.jar`, so it used API 34.
3. Copy [test/](test/) to a folder on the phone, one file per `adb push`. A push of
   several files at once left them named `.p`. `t1_all.py` covers checks 1, 3 and 4,
   `t2_loop.py` check 2, `t3_err.py` an error exit, `t4_flood.py` complete output
   and `t5_child.py` Stop with a program started by the script.

## Pass 2, version 3

Owner asked for the icon and for all the points that were left out of pass 1.

| Choice | Why |
| --- | --- |
| A script from another app runs only after a question. Only `content` URIs; Run works after 0.7 s and not while another window covers the question; the sender's name comes last and without hidden characters | Any app can start the activity |
| A copy that came from another app is not in the recent list, and Run again uses the same copy | The other app could send something else later, without the question |
| Recent scripts: six, stored as a path, or as a document with a kept permission | One tap instead of the file picker |
| Foreground service while a script runs, with Stop. No wake lock | Android may otherwise end the app in the background. The CPU can still sleep with the screen off |
| `python.c` replaces Python's line reader for `input()` | Android's `fgets` starts again after a signal, so ^C had no effect until Enter [M] |

An independent review (a second Claude session, reading only) found no serious
fault and ten smaller ones. All ten were changed in the source.

| Check on the LG G8 | Status |
| --- | --- |
| Icon in system settings and in the notification | pass [M] |
| Opening from Files: question and Run | pass [M] |
| Opening from Files: Cancel, a theme change during the question, and while another script runs | pass [M] before the review changes |
| The service ends with the script | pass [M] |
| The service keeps the script alive after Home and `am kill`; Stop in the notification | pass [M] before the review changes |
| `t6_input.py`: ^C, Ctrl+D and a signal during `input()` | pass [M] |
| Back stops the script and keeps its output, a second Back closes the app; Exit does both. No process, service or recent task is left | pass [M] |
| `t1_all.py`, `t5_child.py` with Stop, `t7_session.py` | pass [M]; badssl.com reset the connection in this run |
| Three quick Backs with the keyboard open | no crash in two runs [M] |
| Without storage permission, Run again keeps the file that the copy wrote | pass [M] |
| A deleted script in the recent list shows an error | pass [M] |

Not tried: a document provider that never answers, a covering window, and a
script that runs for a long time with the screen off.

`tools/check.py` needs Google's `aapt2`. Debian's prints `sdkVersion`, not `minSdkVersion`.

## Version 4 (owner, 2026-12-23)

| Choice | Why |
| --- | --- |
| targetSdk 35, minSdk 29 | Play Protect warns about apps more than two versions behind the phone |
| All files access on Android 11 and later, asked once with a choice to run a copy | From targetSdk 30 the old storage permission does not cover `.py` files [R], and the owner wants scripts to run in place |
| Service type `specialUse`; the question about notifications at the first start | Needed from targetSdk 34 and 33 [R] |

Checked on the LG G8 with a copy under another package name and the native files of version 3 [M]: a script
opened from another app, the question about files, running a copy, `ssl`, `sqlite3`, a child program,
`input()` and the end of the service. `socket.if_nameindex()` now fails with `Permission denied`.
With All files access, a script in Download ran in its own folder, imported the file next to it and wrote a new
one there [M]. Not repeated: Stop, ^C, the recent list and the checks of pass 2.

## Not included

- pip and other modules (owner).
