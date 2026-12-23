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

## Version 6 (owner, 2026-12-23)

- targetSdk 35 with minSdk 29, against the Play Protect warning. The service type is `specialUse`:
  no other type fits a shell, and it has no time limit [R]. On Android 13 and later the app now
  shows the system's own question about notifications, once.
- Lost at targetSdk 30 and up: `ip` prints `Cannot bind netlink socket: Permission denied` [M].
  Under `su` it should still work [I], not tried.
- Checked on the LG G8 with a copy under another package name [M]: prompt, typing, the key rows above
  the keyboard, a running shell after Home, `exit`. Not repeated: `su`, the chroot, rotation, full screen.

## Version 5 (owner, 2026-12-21)

- Startup fallback after the command has started: a nonzero exit before any
  user input (for example `su -c` with a missing program) starts
  `/system/bin/sh`, prints the failed command's output and
  `Startup command failed with exit status N. Starting /system/bin/sh.` in
  the terminal, and keeps the window open. No new dialog or screen. Direct
  exec failures are covered by the same rule; missing or non-executable
  commands keep the earlier pre-spawn fallback. Exits after user input still
  follow Close window when the shell exits; signals (Kill, Stop) are unchanged.
- Input is recorded from key events, code points, extra-key buttons and paste,
  so a normal `false; exit` does not trigger the fallback.

## Version 5 done check (LG G8, 2026-12-21)

| # | Check | Status |
| --- | --- | --- |
| 1 | Startup `/product/bin/su -c /data/local/chroot/debian/missing-command`: window stays open, shows the shell error, `Startup command failed with exit status 127. Starting /system/bin/sh.` and a `~ $` prompt; child pid is `sh` | pass [M] |
| 2 | Startup `/system/bin/no-such-binary`: pre-spawn fallback message and `~ $` prompt | pass [M] |
| 3 | Startup `sh`: type `false`, Enter, `exit`, Enter → app closes to the launcher with no fallback | pass [M] |
| 4 | Real startup `/product/bin/su -c /data/local/chroot/debian/graft`: Debian root `#` prompt appears; user preferences restored afterwards | pass [M] |

## Version 4 (owner, 2026-12-21)

- Extra keys: rows 40 dp (were 48); landscape shows all keys in one row
  (ESC ⇆ CTRL ALT / ― HOME END PGUP PGDN ← ↓ ↑ →), rebuilt on rotation.
- Claude Code went blank after rotating [M]. Cause [M]: when the chroot is
  entered with `su -c …graft`, Magisk starts a new session with no
  controlling terminal (`tpgid=-1` for claude), so the kernel's SIGWINCH on a
  resize reaches `su`, not the program. A hand-sent SIGWINCH redrew it. An
  app-side second resize (same rows/columns, pixel size nudged) did not help
  for the same reason and was removed. Fixed in the chroot entry script
  instead (it takes the terminal on stdin when it has none); with that, four
  rotations kept the conversation drawn. Until then, CTRL+L redraws.
- Font (owner chose System + file, no bundled font): Settings → Terminal →
  Font offers "System monospace" (DroidSansMono on the G8, which lacks `⏵`
  U+23F5 used by Claude Code [M]) or "Choose a font file…" (system picker,
  copied to the app's files as `font.ttf`, checked with
  `Typeface.createFromFile`). [M] on the G8: a picked .ttf showed its name as
  the summary and changed the glyphs at once; back to System worked. The
  first build crashed in `onResume` (renderer not created yet); fixed.
- Full screen switch (Terminal group, default off): hides status and
  navigation bars, swipe shows them briefly. [M]: bars hidden; with the
  keyboard open the key rows stay above it.

## Pass 3 decisions (owner, 2026-12-21)

| Decision | Why |
| --- | --- |
| Overflow menu: Keep screen on ☑, Keep CPU awake ☑, Kill process (pid), Restart session, Settings | Owner. Both checkboxes take effect at once and are removed from Settings |
| Context menu (More…): Select URL, Share transcript, Paste | Owner asked for URL and transcript; later removed Reset and Restart from it as overlapping the overflow |
| Overflow gains Reset terminal (between Kill process and Restart session) | Owner, after seeing that Reset was only in the context menu. Kill process stays (owner did not take up removing it) |
| Settings in Termux/TermOne Plus preference style: group headers, title + summary rows, edits save at once, no Save button, ← in the title bar | Owner. Groups: Shell (startup, initial command, mkshrc, HOME) and Terminal (TERM, text size, close on exit, Notifications) |
| Notification permission: own one-time dialog when a session starts with notifications off, opening the app's system notification page; plus a Notifications row in Settings | Owner wants the app to ask. The system permission dialog needs targetSdk 33; staying at 29 like the other apps (Claude's choice) |
| versionCode 3 | AGENTS.md |

## Pass 3 done check (LG G8)

| # | Check | Status |
| --- | --- | --- |
| 1 | Overflow shows the five items; Keep screen on and Keep CPU awake toggle at once (`dumpsys window` / `dumpsys power`) without a restart, and stay checked after reopening the app | pass [M] 2026-12-21: off/on/off each changed the wake lock count (1→0→1) and `KEEP_SCREEN_ON` (1→0→1) at once; checks kept the saved state across launches. Both left off |
| 2 | Kill process ends the shell (normal exit path); its pid matches `ps` | pass [M]: title "Kill process (11969)" matched `ps`; Kill closed the window, no service left |
| 3 | Context menu: Select URL lists URLs printed by `echo`, tapping one opens a browser; Share transcript opens the share sheet with the text | pass [M]: `echo https://example.com/a, www.debian.org.` listed `www.debian.org` then `https://example.com/a` (trailing punctuation dropped); tap opened Jelly; Share opened the system chooser. Long-press copy not tested |
| 4 | Settings: two groups, summaries show values, an edit survives leaving and reopening Settings, no Save button, both themes | pass [M] in dark theme: Shell/Terminal groups, summaries, ← up; Initial command `echo hi` saved by OK, shown after reopening, ran after Restart session, then cleared. Enter in the dialog does not confirm (OK does). Light theme not checked |
| 5 | With notifications off, starting a session shows the app's dialog once; its button opens the system notification page. With them on, the notification shows and Stop ends the shell | first half pass [M]: dialog shown once, "Open settings" opened `AppNotificationSettingsActivity`, not shown again on relaunch; Settings row reads "Off — tap to allow". Second half pass [M] after the owner allowed notifications: "Terminal / Shell running" in the silent section; Stop ended the shell, service and notification |
| 6 | Earlier checks still pass: prompt, resize, exit and relaunch | prompt and exit/relaunch pass [M]; resize not repeated |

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
- Seen once on the v5 check: right after force-stop and launch, the window
  stayed blank and the forked pty child was stuck in futex before exec; a
  force-stop and relaunch worked. Not investigated.
