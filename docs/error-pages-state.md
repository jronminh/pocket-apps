# Handoff: Browser error pages (paused 2026-12-20)

Working notes. Delete once the pass is finished and recorded in testing.md.

## Decisions by the owner

- This session covers error pages and small Browser fixes. Firefox Focus is
  the main model. File upload is out of scope here, and no code for it exists.
- Proposed scope, accepted with "follow Focus": one native error page with
  address, reason and Try again; invalid certificates stay blocked with no
  way to proceed; Stop before a first answer uses the same page; a site's own
  404 or 500 page is left alone. Other bugs found are listed, not fixed unasked.

## State: committed 2026-12-23, final check not finished

- Done and checked on both phones: the Find in page symbols (see testing.md),
  plus the stray `?` characters in README.md and testing.md.
- Written, final check not finished: `browser/PageState.java`,
  `res/layout/error.xml`, `res/values/errors.xml` and changes in `Browser.java`,
  `Actions.java`, `build.sh` and `res/layout/main.xml`.
- `out/browser.apk` is 60,304 bytes, still versionCode 6. The same file (by
  checksum) is installed on the Galaxy S21 FE and Xperia XZ1 Compact.
- The Dashboard 18 and browser/ROADMAP.md changes were there before this work.

## How it works

- `PageState` is the tag of each WebView. `waiting` is true from the request
  until `onPageStarted`, which WebView calls only when an answer arrives.
- Network errors enter WebView history, so Back uses history. Blocked
  certificates and Stop do not, so Back uncovers the previous page.
- Own choice, not yet reviewed by the owner: Stop while an older page is
  showing keeps that page and shows no error page.

## Test results

Previous build (60,076 bytes), both phones: 30 checks passed, 14 failed.

- Passed on both: Stop in a new tab and retry, Back to the old page, Stop over
  an existing page, the site's own 404, tab list, homepage, no crash.
- Passed on the S21 FE only: expired, wrong host and self-signed certificates.
  The Xperia could not resolve badssl.com during that run.
- Fixed afterwards in code: WebView's own error text was still in the
  accessibility tree; interrupted connections now have their own title.
- Test faults: adb reverse to a dead port gives ERR_EMPTY_RESPONSE, not a
  refusal. The script was corrected.
- Unexplained on the S21 FE: after a retry the title "Alive" appeared without
  the page text; `nope.invalid` gave no error within about 30 seconds.

The rerun on the 60,304 byte build was interrupted and its output was lost.
Treat that build as untested.

## Next

1. Rerun the script and look at the screenshots. It is in the ignored folder
   `out/error-page-test/`: start `srv.py`, then run `t.py`. `lib.py` holds the
   device serials and a screenshot path to update. `b.sh` builds and runs the
   host check.
2. Check both themes, TalkBack, theme change on an error page, and offline.
   Offline needs the owner's OK to switch the network off.
3. Show the owner, then update testing.md and browser/ROADMAP.md. Ask before committing.
