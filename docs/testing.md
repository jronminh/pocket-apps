# Device checks

## What has been tried

The observations below come from device tests on 2026-12-20. Versions refer
to the builds actually exercised on each phone.

| Phone | Build | Observed |
| --- | --- | --- |
| Galaxy S10e, Android 12 | Dashboard 17 | Both themes, enlarged space around the rings, both quota dialogs and an empty crash buffer. |
| Galaxy S10e, Android 12 | Hotspot 3 | The English launcher entry opened the tethering page. |
| Galaxy S10e, Android 12 | Browser 3 | A launcher intent opened Browser and the browser role remained assigned. Search, navigation and an APK download were tested on an earlier build. |
| Xperia XZ1 Compact, Android 14 | Dashboard 15 | Both themes fit 720 × 1280. The fallback All apps icon, picker and launching Files worked. |
| Galaxy S21 FE, Android 15 | Dashboard 15 | Both themes, picker, Files and Usage access worked. Month and Today matched the system totals to two decimal places. |

Both secondary phones lacked a SIM during the test. Live tethered speed and
default Home behavior remain unverified there. Dashboard 17 has only been
tested on the S10e. Battery savings have not been measured.

### Browser 6, 2026-12-20

The Find in page symbol fix (54,018 bytes) passed host checks and was
installed on the Galaxy S21 FE (light) and Xperia XZ1 Compact (dark).
Earlier v6 builds had corrupted button labels. The buttons now read ↑, ↓
and ×. On a local page with three matches, ↓ moved from 1/3 to 2/3, ↑ moved
back and × closed the bar. No Browser crash entries were found.

The zero-tab revision (54,033 bytes) passed host checks and was installed
on all three test phones below. The homepage initially hid the tab button.
Opening Alpha and choosing New tab left only Alpha in the list. An unsent
draft survived returning to Alpha and reopening the homepage. Submitting a
second URL created a second tab. Back closed that tab and × on the last
one returned to the homepage with no tab button. The cookie and localStorage
markers remained after ×. With automatic clearing enabled, Back from the
only page with no history ended the session and both markers were absent on
relaunch. This supersedes earlier last-tab behavior described below.

Galaxy S21 FE, Sharp 701SH and Xperia XZ1 Compact were upgraded from v5.
The S10e was excluded. The initial review build was 49,569 bytes. Host checks
passed. The final build was reinstalled and Settings, Exit, a clean probe
and the empty homepage were rechecked. No Browser crash entries were found.

The toolbar overlay revision (53,699 bytes) passed host checks. On all
three phones in portrait, both menus opened over the toolbar below the
status bar. Tapping New tab in the top row added one tab on each phone.

The compact menu build (53,638 bytes) passed host checks. On all three
phones in portrait the popups occupied 47–50% of the screen width. The
accented New tab row opened a blank tab. Switching to the original page
and closing the blank tab left one tab. The address bar Share button opened
the Android chooser and was hidden on blank tabs and while editing the URL.

The earlier menu build (52,743 bytes) passed host checks and was installed
on the same three phones. Both popups hid the keyboard where visible.
From an edited address, menu Back and Forward navigated to the expected
pages. An earlier build left the old URL selected after Back. The retest
showed the correct address. A delayed HTTP response changed Stop to Reload
while the menu stayed open. Share opened Android's chooser without sending
anything. New tab, tab selection and Exit worked. No Browser crash entries
were found.

During the v6 pass on all three devices:

- Pin eight local test pages via the menu. Check two rows of four, including
  with the keyboard open on the Xperia and Samsung. Hold a tile to move it,
  rename it and open it. All eight survived clearing. Remove the test pins.
- Switch light and dark themes and return to the active page. Scroll down
  and up to hide and show the toolbar. Switch to Google, exit and reopen
  Settings to verify persistence. Restore system theme and DuckDuckGo.
- Set a persistent cookie and localStorage marker on one page. Probe a
  different path on the same origin after Exit and after closing the last
  tab. Both markers were absent with Clear data on exit enabled (the upgrade
  default) and present with it disabled. Each new session had one tab.
- With automatic clearing off, confirm Clear browsing data with nine tabs.
  One blank tab remained, the renamed and reordered pins and preferences
  survived and the probe found neither marker. Restore automatic clearing.

All devices had v5. A host test with simulated package metadata covered
equal, different, missing and unknown installation times and both saved
preferences. An update before first launch can look like an upgrade and
defaults to clearing. No device was wiped to test a clean install.
The fixture had no favicon. Live account logins, physical file preservation,
third-party cookie behavior and the system default chooser were not exercised.

### Browser 5, 2026-12-20

Tested on Galaxy S21 FE (Android 15, WebView 131, light), Sharp 701SH
(Android 10, WebView 80, light) and Xperia XZ1 Compact (Android 14,
WebView 154, dark). The S10e was excluded.

- Serve two named pages on the same local origin over USB reverse forwarding.
  Set a cookie and localStorage marker on the first. Open the second via a
  web intent. Both markers appeared there. The popup listed both titles,
  highlighted the current tab and allowed switching and closing a row.
- Follow a link, go Back and choose Forward. All three returned to the linked
  page. Holding the tab count opened a blank tab and accepted a typed LAN URL.
- Play a fullscreen H.264 video, press Back and open a new tab. The test
  page reported paused playback with a stationary clock on all three phones.
- Stop a delayed top-level navigation before it responds. All three stopped
  loading. On a new tab this left a blank view without a reload button.
- Exit with four tabs, then reopen a probe page. Repeat by closing the last
  tab after setting both markers. Both paths reopened with one tab and no
  markers on all three phones. This checks the next session, not the timing
  of deletion on disk. No Browser crash entries were observed.

During development, Find in page highlighted two known matches, Desktop site
changed the reported user agent and holding a link opened it in another tab.
External sharing, other browser choosers and HTTPS indicators were not
verified in this pass.

### LAN Share 3, 2026-12-23

Tested on an LG G820N (Android 14, LineageOS 21, dark). The other side was the same
network code run by a test program on a computer, not the app on a second phone.

- Pairing while the app was hidden showed a notification with the code. After Codes
  match, a 20 MB file arrived with the same SHA-256. The next one came without a question.
- The phone sent a text to the paired side. A new key with the name of a paired phone
  showed the warning, and Cancel refused it. Forget emptied the list.
- With version 2 the phone was still found 20 seconds after opening Settings, and no
  longer after its task was removed. With version 1 transfers went on after leaving the
  app, turning the screen off and removing the task.

No crash entries were found. The app on both ends, the light theme, Stop, the ten minute
limit, Search every address and a receiver with the screen off were not exercised.

### LAN Share 4, 2026-12-23

The app on both ends: Galaxy S21 FE (Android 15, dark) and LG G820N (Android 14, LineageOS 21,
both themes on the main screen). They shared a Wi-Fi Direct network made by poc/nfc-direct.

- Both showed the same code and paired. A text went each way and the send screen closed itself.
- A 60 MB file shared from Files arrived with the same SHA-256 while both apps were hidden.
- A text arrived while the LG's screen was off for 15 seconds, on USB power.
- Turn off at once and Stop in the notification ended the service. No crash entries were found.

The send screen was opened by adb for texts, not from the menu on selected text. The ten
minute limit, long standby on battery and the search of every address were not exercised.

## Repeat on an approved test phone

1. List devices and select the intended phone. Record its original theme,
   default apps and usage access. Check the crash buffer before testing.
2. Open Dashboard in both themes. Check all eight cards fit without scrolling.
   Assign All apps, launch an app, return and clear the slot with No app.
   Hold each ring to check the permission path or quota dialog. A short tap
   should leave the dashboard unchanged.
3. With permission to use data, compare a sustained mobile transfer with the
   displayed average. Compare usage totals over the same local day and billing
   cycle. A zero rate with no SIM cannot establish that tethered traffic counts.
4. Open Hotspot and check the tethering page appears. Leave the switches alone
   unless changing the shared connection is part of the approved test.
5. Open a web link in Browser, navigate back, then download a known test file
   and compare its contents with the original.
6. Check for new crashes and restore any temporary settings. Keep device
   identifiers and unfiltered logs out of the repository.
