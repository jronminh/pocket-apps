# Browser roadmap

Keep Browser useful as the only browser on a clean Android install. Use the
system WebView, plain Java and Android widgets. Aim for a signed APK under
100 KB. Track size alongside usability and compatibility.

## Review process

Each unchecked item is a proposed pass. Agree on scope and a visible check
with the owner before starting. Show a working build, report what passed and
what remains rough, then stop for hands-on review. Wait for an explicit
go-ahead before starting the next pass. Ask before installing or committing.

For each build, follow [README.md](README.md), run the host check and record
the APK size. Check UI changes in light and dark themes on approved devices.
Keep observed results in [docs/testing.md](docs/testing.md).

## v5 — Committed checkpoint

- [x] Session tabs, compact address bar, page actions and fullscreen media.
  Commit `5bc16d1`, signed APK 33,640 bytes. See [device results](docs/testing.md#browser-5-2026-12-20).
- [ ] Revisit Stop on a new tab. Stopping before the first response left a
  blank page with no Reload button. Review the retry interaction.

## v6 — Homepage, pins and settings (owner review pending)

The signed compact menu revision is 53,638 bytes. See [device results](docs/testing.md#browser-6-2026-12-20).
New installs retain site data. Upgrades default to clearing it on exit.
Review the menu and setting choices before committing. Theme changes
recreate WebViews and may lose per-tab desktop mode and unsubmitted address
edits. These two cases were identified by code review and remain untested.

- [x] **Homepage.** Show a lightweight start page on launch and in new tabs.
  Try it empty and with eight sample shortcuts in two rows. Check the layout
  with the keyboard open on a small screen. No suggested sites or automatic
  requests to pinned sites.
- [x] **Pin a URL.** Offer Pin to homepage with editable name and URL.
  Use a locally available favicon or an initial. Try adding, opening,
  editing, reordering and removing a pin, including a LAN address.
  Verify pins survive Exit.
- [x] **Settings.** Add a dedicated screen with Back navigation. Review
  search engine, theme, default browser, browsing preferences and Browser
  and WebView versions. Change a setting, reopen Browser and verify it stuck.
- [x] **Privacy and retention.** Support a normal mode that keeps
  logins and site data, optional Clear data on exit, and manual clearing.
  Test both modes with a cookie and localStorage marker across
  Exit and closing the last tab. Preserve pins, settings and downloaded
  files. Keep tabs session-only in both modes.

## v7 — Site information and connections

- [ ] **Site information.** Open from the address bar. Compare HTTP and
  HTTPS, then inspect certificate subject, issuer, validity, public key
  and SHA-256 fingerprint against a known certificate.
- [ ] **Connection errors.** Explain expired, untrusted and mismatched
  certificates. Test Back and Retry. Invalid connections must stay blocked.
- [ ] **HTTP authentication.** Try a local Basic authentication challenge.
  Verify the displayed host and realm, successful login, rejection and Cancel.

## v8 — Everyday web interactions

- [ ] **File upload.** Choose a file through Android and verify the received
  content on a test page. Cancel and reopen the picker.
- [ ] **Save images.** Hold an image, confirm the download and compare the
  saved file with its source. Also try an image inside a link.
- [ ] **App links.** Review when to offer another app. Try a link with and
  without a handler and verify Back returns to the original tab.
- [ ] **Usability review.** Try toolbar hiding on scroll, full URL display
  and large text on a small screen. Recheck tab switching and fullscreen.

## Candidates for later review

Consider advanced controls for JavaScript, images, cookies, mixed content,
Safe Browsing, HTTPS-only mode with LAN access, and per-site data management.
Check WebView support and permission needs before scheduling any of them.
