# Dashboard

Shows mobile speed and data use, with four app shortcuts. It can be the home
screen. Package `local.dashboard`, Android 10 or later.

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
  the activity stops. See [Dashboard.java](Dashboard.java) and
  [Stats.java](Stats.java).
