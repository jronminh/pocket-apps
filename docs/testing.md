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
