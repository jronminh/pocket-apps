# Browser

A small browser on the system WebView for links, searches and downloads.
Package `local.browser`, Android 10 or later. Planned work is in the
[roadmap](ROADMAP.md).

Browser requires a working, up-to-date WebView. Bare hostnames use HTTPS,
local IP addresses use HTTP and search terms go to DuckDuckGo by default.

## Tabs and navigation

The homepage does not count as a tab. The tab button appears when the first
page opens. Tap the count to switch or close tabs, or hold it to return to
the homepage. Opening a page there creates a tab. Hold a link
to open it in another tab. Tap the address to edit the full URL.
Tap Share in the address bar or **New tab** at the top of the tab list.
The menu's top row contains Back, Forward and Reload or Stop.
Hold a link to copy its address directly.
Back leaves fullscreen first, then follows page history or closes the tab.
On the homepage, Back returns to the last viewed tab if available.
Closing the last tab with × returns to the homepage and keeps the session.
Back with no tabs or at the start of the only tab exits Browser.

## Homepage shortcuts

Use **Add** on the homepage or **Pin to homepage** on a page to save up to
eight shortcuts. Hold one to edit, move or remove it.
The homepage uses saved icons or initials and makes no requests to pinned sites.

## Settings and privacy

Open **Settings** from the menu to choose a search engine, theme and browsing
preferences. Tabs share site data and close when the session ends. New installs
keep site data by default. Upgrades from v5 keep **Clear data on exit** on.
When enabled, Browser requests clearing cookies, web storage and cache on
Exit, when Back ends a session and again at fresh launch. Android may kill
the process without a callback. **Clear browsing data** closes all tabs and
starts a new session. Both clearing methods preserve settings and pins,
including their saved URLs and icons.
Downloads remain in the public Download folder. Downloads
can carry cookies across redirects. See [Browser.java](Browser.java).
