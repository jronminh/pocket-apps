# Terminal

Opens one terminal session running a shell or a chosen startup command.
Package `local.term`, Android 10 or later, 64-bit ARM phones only.

- The startup command is `sh` by default. The app never switches to `su` on
  its own. If the startup command fails before any input, it falls back to `sh`.
- Two rows of extra keys sit above the keyboard, or one row in landscape.
  **More…** opens Select URL, Share transcript and Paste.
- The menu can keep the screen or CPU awake, kill the process, reset the
  terminal, restart the session and open Settings.
- Settings cover the startup and initial commands, HOME, `TERM`, text size,
  font, full screen, closing on exit and notifications.

Terminal includes Termux's [terminal libraries](vendor/README.md), under the
Apache License 2.0, and a small native library. See the [notes](NOTES.md) for
decisions, device checks and known limits.
