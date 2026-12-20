# Device checks

## What has been tried

The observations below come from device tests on 2026-12-20. Versions refer
to the builds actually exercised on each phone.

| Phone | Build | Observed |
| --- | --- | --- |
| Galaxy S10e, Android 12 | Dashboard 17 | Both themes, enlarged space around the rings, both quota dialogs and an empty crash buffer. |
| Galaxy S10e, Android 12 | Hotspot 3 | The English launcher entry opened the tethering page. |
| Galaxy S10e, Android 12 | Browser 3 | A launcher intent opened Browser and the browser role remained assigned. Search, navigation and an APK download were tested on an earlier build. |
| Xperia XZ1 Compact, Android 14 | Dashboard 15 | Both themes fit 720 ? 1280. The fallback All apps icon, picker and launching Files worked. |
| Galaxy S21 FE, Android 15 | Dashboard 15 | Both themes, picker, Files and Usage access worked. Month and Today matched the system totals to two decimal places. |

Both secondary phones lacked a SIM during the test. Live tethered speed and
default Home behavior remain unverified there. Dashboard 17 has only been
tested on the S10e. Battery savings have not been measured.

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
