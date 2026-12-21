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

## Pass 2 decisions (owner, 2026-12-21)

Owner asked for Termux's two-row keys, keep-screen-on, a wake lock and a
foreground service ("làm luôn hết"). This reverses pass 1's "no service, no
wake lock". Details chosen by Claude, open to change:

| Decision | Why |
| --- | --- |
| Rows `ESC / ― HOME ↑ END PGUP` and `⇆ CTRL ALT ← ↓ → PGDN` (Termux's default) | Owner's screenshot |
| Keep screen on: settings switch, default off, window flag while the activity is visible | No permission needed |
| Foreground service while a session runs, notification with Stop; tap opens the app | Only a foreground service keeps the process from being killed in the background [I] |
| Partial wake lock: settings switch, default off, held by the service while a session runs | Wake lock alone does not keep the process alive [I] |
| New permissions `FOREGROUND_SERVICE`, `WAKE_LOCK`; versionCode 2 | Owner agreed to the service; AGENTS.md asks for owner consent to permissions |

## Pass 2 done check (LG G8)

| # | Check | Status |
| --- | --- | --- |
| 1 | Two rows drawn; HOME/END move the cursor on the mksh line; PGUP/PGDN page in `less` | pass [M] 2026-12-21: `cho abc` + HOME `e` + END `d` ran `echo abcd`; in chroot `seq 1 500 \| less` PGDN put line 39 on top, PGDN+PGUP back to 39 |
| 2 | Keep-screen-on off by default; on → `dumpsys window` shows `FLAG_KEEP_SCREEN_ON` for the activity | pass [M]: absent by default, present after the switch |
| 3 | With a session running: notification shown, service foreground; app in background + `am kill local.term` → shell (`sleep 600`) still alive | service part pass [M]: `isForeground=true`, process state 4 in background, app and `sleep` alive after `am kill`. Notification NOT shown: `POST_NOTIFICATIONS` is not granted and Android did not ask (see Still rough) |
| 4 | Wake lock switch on → `dumpsys power` lists a partial wake lock for `local.term`; off → none | pass [M]: none by default; `PARTIAL_WAKE_LOCK 'local.term:session'` after the switch and a restart |
| 5 | `exit` or Stop → service stops, notification gone, no wake lock; app opens again with a new shell | `exit` pass [M]: no service record, no held wake lock, relaunch started a new foreground service. Stop not tested (no notification) |
| 6 | Pass 1 checks 3 and 5 still pass (resize, exit) | pass [M]: keyboard resize with two rows; exit and relaunch as above. Rotation not repeated |
| 7 | More… opens a context menu: Paste, Reset terminal, Restart session, Settings | pass [M]: menu shown (Paste disabled with an empty clipboard); Copy then More… → Paste inserted `mkdir`; after `printf '\033[31m'`, Reset made new output default colour |
| 8 | Prompt: `~` for HOME, exit code, `$`/`#`; TERM from Settings kept | pass [M]: `~ $`, `~/sub $`, `1\|~/sub $`, `/system $`; under `su` (HOME=/) `/data #` and `~ #` at `/`. `/system/etc/mkshrc` exports `TERM=xterm-256color` itself, so the rc now restores the app's TERM after sourcing it. A `!` in PS1 becomes the history number in mksh, so the prompt code avoids it |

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
- Notification permission: on the G8 (Android 14, targetSdk 29)
  `POST_NOTIFICATIONS` stayed `granted=false` and no prompt appeared, even
  after the channel is created from the activity. The foreground service still
  works, but its notification and Stop button are hidden. The owner can allow
  notifications for Terminal in system settings; whether a fresh install
  prompts is untested.
- Background jobs (`cmd &`) outlive the shell when it exits or is restarted;
  mksh does not hang them up (seen with `sleep 600 &`).
- Copy/paste works through the vendored selection bar (tested in pass 2).
- Landscape with the keyboard open leaves about 4 rows; `mc` drew overlapping
  fragments there until the next resize. Likely `mc` itself [I]; to confirm,
  run the same in Termux or shrink the text size and compare.
- No service: Android may kill the process in the background, which ends the
  shell and any chroot session (accepted for pass 1).
