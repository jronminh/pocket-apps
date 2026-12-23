# PyRunner

Runs a Python script saved on the phone and shows it in a terminal.
Package `local.pyrunner`, Android 10 or later, 64-bit ARM phones only.

- **Open script** picks a `.py` file. The last six are listed on the start
  screen and under **Recent scripts** in the menu. A file manager can also open
  a script in PyRunner, which then asks before it runs.
- The script runs in its own folder, so it can import the files next to it and
  write new ones there. This needs All files access, or the storage permission on Android 10. Without it, PyRunner
  runs a copy that cannot see the other files.
- **^C** interrupts the script. **Stop** in the menu or Back ends it and keeps its
  output on the screen. **Run again** or Enter starts it again after it has ended.
- **Exit** in the menu ends the script and closes the app. Back closes the app
  when no script is running.
- A script keeps running when you leave the app. Android may still slow it down
  while the screen is off. The notification has a Stop button, but on Android 13
  or later you may first have to allow notifications in the system settings.

PyRunner contains Python 3.14 and its standard library. There is no pip, and no
other modules can be installed. **A script can read and change your files and use
the Internet**, so run only scripts that you trust.

The app includes the official [Python for Android](https://www.python.org/downloads/android/)
under the Python license, and Termux's [terminal libraries](../terminal/vendor/README.md)
under the Apache License 2.0. See the [notes](NOTES.md) for decisions, device checks
and known limits.
