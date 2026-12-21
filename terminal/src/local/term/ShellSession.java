package local.term;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.AtomicFile;
import android.util.Log;

import com.termux.terminal.TerminalSession;
import com.termux.terminal.TerminalSessionClient;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The session can outlive its Activity. All session state is accessed on the main thread. */
final class ShellSession implements SessionClient {
    private static final String DEFAULT_SHELL = "/system/bin/sh";
    private static final File SYSTEM_RC = new File("/system/etc/mkshrc");
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    final TerminalSession terminal;
    final boolean closeOnExit;
    float sizeSp;
    boolean restartRequested;
    MainActivity client;

    private final String fallbackMessage;
    private final String initialCommand;
    private final boolean fallbackShell;
    private boolean initialized;
    private boolean inputReceived;

    ShellSession(Context context, String forcedFallback) throws IOException {
        SharedPreferences prefs = SettingsActivity.preferences(context);
        File privateHome = context.getDir("home", Context.MODE_PRIVATE);
        String home = prefs.getString(SettingsActivity.HOME, "");
        if (home.isEmpty()) home = privateHome.getAbsolutePath();
        File cwd = new File(home);
        if (!cwd.isAbsolute() || !cwd.isDirectory() || !cwd.canExecute()) cwd = privateHome;

        List<String> args = splitCommand(prefs.getString(SettingsActivity.STARTUP, SettingsActivity.DEFAULT_STARTUP));
        File command = args.isEmpty() ? null : resolveCommand(args.get(0), cwd);
        fallbackShell = forcedFallback != null || command == null || !command.isFile() || !command.canExecute();
        if (fallbackShell) {
            command = new File(DEFAULT_SHELL);
            args.clear();
            args.add(DEFAULT_SHELL);
            if (forcedFallback == null) forcedFallback = context.getString(R.string.startup_fallback);
        } else {
            args.set(0, command.getPath());
        }
        fallbackMessage = forcedFallback;
        initialCommand = prefs.getString(SettingsActivity.INITIAL, "");
        closeOnExit = prefs.getBoolean(SettingsActivity.CLOSE_ON_EXIT, true);
        sizeSp = prefs.getInt(SettingsActivity.TEXT_SIZE, SettingsActivity.DEFAULT_SIZE);

        String term = prefs.getString(SettingsActivity.TERM, SettingsActivity.DEFAULT_TERM);
        File rc = writeRc(context, prefs.getBoolean(SettingsActivity.SOURCE_MKSHRC, true));
        Map<String, String> environment = new HashMap<>(System.getenv());
        environment.put("TERM", term.isEmpty() ? SettingsActivity.DEFAULT_TERM : term);
        environment.put("HOME", home);
        environment.put("ENV", rc.getAbsolutePath());
        environment.put("TMPDIR", context.getCacheDir().getAbsolutePath());
        String[] env = new String[environment.size()];
        int index = 0;
        for (Map.Entry<String, String> entry : environment.entrySet()) {
            env[index++] = entry.getKey() + "=" + entry.getValue();
        }
        terminal = new TerminalSession(command.getPath(), cwd.getAbsolutePath(), args.toArray(new String[0]), env, null, this);
    }

    private static File resolveCommand(String word, File cwd) {
        if (word.isEmpty()) return null;
        if (word.indexOf('/') < 0) return new File("/system/bin", word);
        File path = new File(word);
        return path.isAbsolute() ? path : new File(cwd, word);
    }

    static List<String> splitCommand(String command) {
        List<String> args = new ArrayList<>();
        StringBuilder word = new StringBuilder();
        boolean quoted = false;
        boolean started = false;
        for (int i = 0; i < command.length(); i++) {
            char ch = command.charAt(i);
            if (ch == '"') {
                quoted = !quoted;
                started = true;
            } else if (!quoted && Character.isWhitespace(ch)) {
                if (started) {
                    args.add(word.toString());
                    word.setLength(0);
                    started = false;
                }
            } else {
                if (ch == '\\' && i + 1 < command.length()) {
                    char next = command.charAt(i + 1);
                    if (next == '\\' || next == '"') ch = command.charAt(++i);
                }
                word.append(ch);
                started = true;
            }
        }
        if (quoted) args.clear();
        else if (started) args.add(word.toString());
        return args;
    }

    private static File writeRc(Context context, boolean sourceSystem) throws IOException {
        File etc = new File(context.getFilesDir(), "etc");
        if (!etc.isDirectory() && !etc.mkdirs()) throw new IOException("Cannot create " + etc);
        String rc = "";
        if (sourceSystem && SYSTEM_RC.isFile()) {
            // The system file exports its own TERM; keep the one from Settings.
            rc = "_term_TERM=$TERM\n. /system/etc/mkshrc\nexport TERM=$_term_TERM\nunset _term_TERM\n";
        }
        // Shorter prompt: ~ for HOME, the last exit code when non-zero, $ or #.
        rc += "if (( USER_ID )); then PS1='$'; else PS1='#'; fi\n"
                + "PS1='${|\n\tlocal e=$? p=${PWD:-?}\n\t(( e )) && REPLY+=\"$e|\"\n"
                + "\tif [[ $p = \"$HOME\" ]]; then p=\\~\n"
                // No '!' here: mksh replaces it with the history number in PS1.
                + "\telif [[ $HOME = / ]]; then :\n"
                + "\telif [[ $p = \"$HOME\"/* ]]; then p=\\~${p#\"$HOME\"}; fi\n"
                + "\tREPLY+=$p\n\treturn $e\n} '\"$PS1 \"\n";
        rc += "if [ -f \"$HOME/.shrc\" ]; then . \"$HOME/.shrc\"; fi\n";
        File file = new File(etc, "mkshrc");
        AtomicFile atomicFile = new AtomicFile(file);
        FileOutputStream output = atomicFile.startWrite();
        try {
            output.write(rc.getBytes(StandardCharsets.UTF_8));
            atomicFile.finishWrite(output);
        } catch (IOException e) {
            atomicFile.failWrite(output);
            throw e;
        }
        return file;
    }

    void onEmulatorReady() {
        if (initialized) return;
        initialized = true;
        if (fallbackMessage != null) {
            byte[] message = (fallbackMessage + "\r\n").getBytes(StandardCharsets.UTF_8);
            terminal.getEmulator().append(message, message.length);
        }
        if (!initialCommand.isEmpty()) {
            MAIN.postDelayed(() -> {
                if (terminal.getPid() > 0 && !restartRequested) terminal.write(initialCommand + "\r");
            }, 500);
        }
    }

    void inputReceived() {
        inputReceived = true;
    }

    /** True when the configured command ended with an error before the user interacted. */
    boolean startupFailed() {
        return !fallbackShell && !restartRequested && !inputReceived && terminal.getExitStatus() > 0;
    }

    /** Output of the failed startup command, without the vendored exit marker. */
    String failureOutput() {
        if (terminal.getEmulator() == null) return "";
        String text = terminal.getEmulator().getScreen().getTranscriptText().trim();
        int marker = text.lastIndexOf("[Process completed");
        if (marker >= 0) {
            int lineStart = text.lastIndexOf('\n', marker);
            text = (lineStart < 0 ? "" : text.substring(0, lineStart)).trim();
        }
        if (text.length() > 2000) text = text.substring(text.length() - 2000);
        return text;
    }

    @Override public void onTextChanged(TerminalSession session) {
        if (client != null) client.onTextChanged(session);
    }

    @Override public void onSessionFinished(TerminalSession session) {
        SessionService.onShellFinished(this);
        MainActivity.onShellFinished(this);
    }

    @Override public void onCopyTextToClipboard(TerminalSession session, String text) {
        if (client != null) client.onCopyTextToClipboard(session, text);
    }

    @Override public void onPasteTextFromClipboard(TerminalSession session) {
        if (client != null) client.onPasteTextFromClipboard(session);
    }

    @Override public void onColorsChanged(TerminalSession session) {
        if (client != null) client.onColorsChanged(session);
    }
}

interface SessionClient extends TerminalSessionClient {
    @Override default void onTextChanged(TerminalSession session) {}
    @Override default void onSessionFinished(TerminalSession session) {}
    @Override default void onCopyTextToClipboard(TerminalSession session, String text) {}
    @Override default void onPasteTextFromClipboard(TerminalSession session) {}
    @Override default void onColorsChanged(TerminalSession session) {}
    @Override default void onTitleChanged(TerminalSession session) {}
    @Override default void onBell(TerminalSession session) {}
    @Override default void onTerminalCursorStateChange(boolean state) {}
    @Override default Integer getTerminalCursorStyle() { return null; }
    @Override default void logError(String tag, String message) { Log.e(tag, message); }
    @Override default void logWarn(String tag, String message) { Log.w(tag, message); }
    @Override default void logInfo(String tag, String message) { Log.i(tag, message); }
    @Override default void logDebug(String tag, String message) { Log.d(tag, message); }
    @Override default void logVerbose(String tag, String message) { Log.v(tag, message); }
    @Override default void logStackTraceWithMessage(String tag, String message, Exception e) { Log.e(tag, message, e); }
    @Override default void logStackTrace(String tag, Exception e) { Log.e(tag, "Terminal error", e); }
}
