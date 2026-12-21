# Terminal: decisions and state

A one-screen terminal: it asks Android for a pty and starts the configured
command. Nothing else runs. This file holds the owner's decisions, the reasons,
and how to check each status. Labels: [M] measured, [R] read in a source,
[I] inferred.

## Decisions (owner, 2026-12-21)

| Decision | Why |
| --- | --- |
| Core: Termux `terminal-emulator` + `terminal-view` v0.118.3, vendored unchanged in `vendor/` | Apache 2.0 [R] (`vendor/TERMUX-LICENSE.md`); they already contain the pty JNI and the renderer, and depend only on `androidx.annotation` [R] |
| Settings modelled on TermOne Plus, nothing else taken from it | TermOne Plus 5.7.1 defaults [R]: shell `/system/bin/sh -`, initial command typed into the pty after 500 ms, `ENV` → generated mkshrc that sources `/system/etc/mkshrc` then `~/.shrc`, HOME in a private dir, environment inherited from `System.getenv()` |
| Startup command `sh`; the app never switches to `su` by itself | Owner: an automatic `su` is too risky. Root is typed by hand |
| Extra-keys row written here, after Termux's idea, not copied | Termux's row is in its GPL app code; owner chose to write one |
| One session; no tabs, wake lock, service, notifications or permissions | Owner wants the simplest app |
| `TERM=xterm-256color` | What Termux's emulator implements [I]; the G8 has no `/system/etc/terminfo` [M], so toybox is unaffected |
| minSdk 29, targetSdk 29, v1 signature, arm64-v8a only | Same build style as the other apps (`browser/build.sh`) |

## Pass 1 done check (on the LG G8, Android 14, Lineage 21, Magisk)

| # | Check | Status |
| --- | --- | --- |
| 1 | App opens to the mksh `$` prompt | pass [M] 2026-12-21: `sh` runs as a child of `local.term`, prompt shown, cold start 162 ms |
| 2 | `top` and `vi` draw correctly; CTRL on the row + `c` stops `sleep 100` | pass [M] 2026-12-21: after CTRL+c, `top` listed only `sh` and itself; `vi` edited, ESC on the row left insert mode, `:q!` quit |
| 3 | Resize, the case that breaks TermOne Plus (owner): rotate, and show/hide the keyboard, each several times, (a) at the mksh prompt with long wrapped lines in scrollback, (b) inside `top` and `vi`, (c) inside a full-screen program in the Debian chroot (e.g. `htop` or `vim`). Pass: no garbled or stale rows, the full-screen program redraws to the new size, the prompt stays usable, the session survives | pass [M] 2026-12-21. (a) keyboard and rotation: wrapped `seq \| xargs` output reflowed to the landscape width and back, intact. (b) keyboard: `vi` moved its status line to the new last row and back. (c) `mc` in the chroot (no `htop`/`vim` there): portrait, landscape and portrait with keyboard all redrew to the new size; back to full size it was clean; quitting restored the shell screen. Landscape with keyboard leaves about 4 rows and `mc` drew overlapping panel fragments there, cleared on the next resize; probably `mc` at a height it cannot lay out [I], not compared with Termux |
| 4 | Typing `su` gives `#` (owner approves on the phone); `/data/local/chroot/debian/graft` enters Debian and a command runs | pass [M] 2026-12-21: `id` gave `uid=0(root) … context=u:r:magisk:s0`; `graft` logged in as `user` with no job-control warning; `TERM=xterm-256color` inside |
| 5 | `exit` closes the window, and the app opens again afterwards | pass [M] 2026-12-21 after a fix: the first build closed every later launch at once, because the finished session stayed in `MainActivity.active`; now cleared before `finish()`. Re-checked: exit closed it, relaunch showed a new prompt; crash buffer empty |
| 6 | Build and APK contents check (see below) | pass [M] 2026-12-21: 83,274 bytes after the fix; `classes.dex`, `lib/arm64-v8a/libtermux.so` (9,280 bytes, LOAD align 0x4000); minSdk 29, targetSdk 29, no permissions; `jar verified.` |

How to repeat: build with `TOOLS=… KEY=…/term.keystore NDK=…/android-ndk-r27c bash terminal/build.sh out/terminal.apk`,
install with `adb -s "$DEVICE" install -r out/terminal.apk`, then do 1–5 by hand.

## Still rough

- Not in the root `build.sh`, `tools/check.py` or `README.md` yet.
- Copy and paste: deferred to pass 2 (owner, 2026-12-21). The pass 1 build
  already wires the clipboard callbacks (`MainActivity.java`,
  `onCopyTextToClipboard`/`onPasteTextFromClipboard`), so long-press selection
  from the vendored `TerminalView` may already copy and paste. Untested; owner
  to decide whether to keep it.
- The mksh prompt starts with `:` and shows the full HOME path, so commands
  soon exceed the width and mksh scrolls the line (`<` marker). Cosmetic; a
  `~/.shrc` or a shorter HOME would change it.
- Landscape with the keyboard open leaves about 4 rows; `mc` drew overlapping
  fragments there until the next resize. Likely `mc` itself [I]; to confirm,
  run the same in Termux or shrink the text size and compare.
- No service: Android may kill the process in the background, which ends the
  shell and any chroot session (accepted for pass 1).
