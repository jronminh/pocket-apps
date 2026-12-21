# Vendored Termux terminal libraries

Copied unchanged from Termux, tag `v0.118.3`
(commit `5b657c6adf4304e5198951ce815fe0205dcac29c`), the `src/main` folders of:

- `terminal-emulator/` → `terminal-emulator/main/` (Java emulator, `jni/termux.c` pty code)
- `terminal-view/` → `terminal-view/main/` (the `TerminalView` widget)

Termux as a whole is GPLv3, but these two libraries are released under the
Apache License 2.0 (see `TERMUX-LICENSE.md`, "Exceptions"; full text in
`LICENSE-APACHE-2.0`). Do not edit these files; put local code in `../src/`.
The only outside dependency is `androidx.annotation` (`Nullable`,
`RequiresApi`), which the build satisfies with compile-time stubs.
