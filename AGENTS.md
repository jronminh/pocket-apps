# Working on Pocket Apps

- Keep the six apps independently buildable. Use plain Java, Android APIs
  and platform widgets. Keep English strings in resources and check both themes.
- Terminal (terminal/, `local.term`) is the exception: it vendors Termux's
  terminal-emulator and terminal-view (Apache 2.0) under terminal/vendor/ and
  builds one JNI library with the Android NDK. Keep the vendored files and
  their license notices unchanged; put local code outside vendor/. It only
  opens a pty and starts the configured shell, `sh` by default; never make it
  switch to `su` on its own. See terminal/NOTES.md for its decisions and state.
- PyRunner (pyrunner/, `local.pyrunner`) also uses the NDK. It ships the
  official Android Python and builds a small C program that starts it, with
  Terminal's vendored files for the screen. A script sent by another app must
  never run without the question to the user. See pyrunner/NOTES.md.
- LAN Share (lanshare/, `local.lanshare`) has one screen: a switch, the phones found and a log with
  one line for each request. The user accepts or declines every request; nothing is saved before that.
  No pairing, settings or second screen. Notifications only open the log. Sending starts from Share or
  selected text. Its look follows Browser and Terminal. Run lanshare/test.sh after changing its network code.
- poc/ holds experiments. Keep them out of build.sh, tools/check.py and releases.
- Every app targets API 35 and is signed by tools/sign.sh. Play Protect warns about apps more
  than two versions behind the phone. Keep each minSdk. API 36 ends the opt-out from drawing
  behind the system bars, and API 37 needs a permission for the local network.
- Keep the package names, key aliases and version codes compatible with
  installed builds. Increment the version of an app when releasing an update.
  Hotspot lives in hotspot/ and signs with shortcuts.keystore. LAN Share signs with
  term.keystore since version 5 (owner, 2026-12-23), so version 4 has to be removed first.
- Keep sampling tied to the visible dashboard. Preserve the fallback artwork
  when One UI resources are absent. Avoid new permissions and services unless
  the feature needs them and the owner agrees.
- Never commit keys, signed APKs, raw device captures or personal identifiers.
  Keep signing keys outside the checkout. Never replace an existing key.
- Build and run the host check in docs/building.md. For device checks follow
  docs/testing.md. Distinguish observed results from untested behavior.
- Ask before installing, changing defaults, switching network settings,
  committing or publishing. A reboot or USB mode change can disconnect users.
