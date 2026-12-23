package local.term;

import android.Manifest;
import android.app.Activity;
import android.content.res.Configuration;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.FileUriExposedException;
import android.util.TypedValue;
import android.view.ContextMenu;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Toast;
import android.widget.ToggleButton;

import com.termux.terminal.KeyHandler;
import com.termux.terminal.TerminalColors;
import com.termux.terminal.TerminalEmulator;
import com.termux.terminal.TerminalSession;
import com.termux.terminal.TextStyle;
import com.termux.view.TerminalView;
import com.termux.view.TerminalViewClient;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class MainActivity extends Activity implements TerminalViewClient, SessionClient {
    private static final int SETTINGS = 1;
    private static final int RESTART = 2;
    private static final int PASTE = 3;
    private static final int RESET = 4;
    private static final int KEEP_SCREEN_ON = 5;
    private static final int KEEP_CPU_AWAKE = 6;
    private static final int KILL_PROCESS = 7;
    private static final int SELECT_URL = 8;
    private static final int SHARE_TRANSCRIPT = 9;
    private static final int MAX_SHARED_LENGTH = 100_000;
    private static final String NOTIFICATIONS_ASKED = "notifications_asked";
    private static final String URL_TAIL = "[^\\s<>\"'`(){}]";
    private static final Pattern URL_PATTERN = Pattern.compile(
            "\\b(?:(?:https?|ftp|file)://" + URL_TAIL + "+"
                    + "|www\\.[a-z0-9-]+(?:\\.[a-z0-9-]+)*(?::[0-9]+)?(?:[/?#]" + URL_TAIL + "*)?)",
            Pattern.CASE_INSENSITIVE);

    private static ShellSession active;
    private TerminalView view;
    private ToggleButton ctrl;
    private ToggleButton alt;
    private boolean startError;
    private LinearLayout root;
    private LinearLayout keyBar;
    private boolean landscape;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);

        view = new TerminalView(this, null);
        view.setTerminalViewClient(this);
        view.setFocusableInTouchMode(true);
        view.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        view.setOnKeyListener((v, code, event) -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN || event.isSystem()
                    || KeyEvent.isModifierKey(code) || (!readControlKey() && !readAltKey())) {
                return false;
            }
            // KeyHandler can consume a key without going through onCodePoint.
            boolean handled = view.onKeyDown(code, event);
            if (handled) clearModifiers();
            return handled;
        });
        layout.addView(view, new LinearLayout.LayoutParams(-1, 0, 1));
        root = layout;
        landscape = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        keyBar = extraKeys(landscape);
        layout.addView(keyBar, new LinearLayout.LayoutParams(-1, -2));
        setContentView(layout);
        view.requestFocus();
        registerForContextMenu(view);
        SessionService.createChannel(this);
        view.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (!startError && view.getCurrentSession() == null) connect();
        });
    }

    @Override
    public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        boolean nowLandscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE;
        if (nowLandscape == landscape) return;
        landscape = nowLandscape;
        boolean ctrlOn = ctrl.isChecked();
        boolean altOn = alt.isChecked();
        int index = root.indexOfChild(keyBar);
        root.removeView(keyBar);
        keyBar = extraKeys(landscape);
        root.addView(keyBar, index, new LinearLayout.LayoutParams(-1, -2));
        ctrl.setChecked(ctrlOn);
        alt.setChecked(altOn);
    }

    @Override
    protected void onResume() {
        super.onResume();
        SharedPreferences prefs = SettingsActivity.preferences(this);
        applyKeepScreenOn(prefs.getBoolean(SettingsActivity.KEEP_SCREEN_ON, false));
        applyFullScreen(prefs.getBoolean(SettingsActivity.FULL_SCREEN, false));
        applyFont();
    }

    private String appliedFont;

    /** Sets the chosen font once the renderer exists; recreates it only when the choice changed. */
    private void applyFont() {
        if (view.mRenderer == null) return;
        SharedPreferences prefs = SettingsActivity.preferences(this);
        String font = prefs.getBoolean(SettingsActivity.FONT_FILE, false)
                ? "file:" + prefs.getLong("font_stamp", 0) : "system";
        if (font.equals(appliedFont)) return;
        appliedFont = font;
        view.setTypeface(SettingsActivity.typeface(this));
    }

    /** Hides the status and navigation bars; a swipe from the edge shows them for a moment. */
    private void applyFullScreen(boolean on) {
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController bars = getWindow().getInsetsController();
            if (bars == null) return;
            int types = WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars();
            if (on) {
                bars.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                bars.hide(types);
            } else {
                bars.show(types);
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(on
                    ? View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY : 0);
        }
    }

    private void applyKeepScreenOn(boolean keepOn) {
        int flag = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
        if (keepOn) {
            getWindow().addFlags(flag);
        } else {
            getWindow().clearFlags(flag);
        }
    }

    private void connect() {
        if (isFinishing() || isDestroyed() || view.getWidth() == 0 || view.getHeight() == 0) return;
        String fallbackMessage = null;
        if (active != null && !active.terminal.isRunning()) {
            if (active.startupFailed()) fallbackMessage = startupFailure(active);
            if (active.restartRequested || fallbackMessage != null) {
                active.client = null;
                active = null;
            }
        }
        if (active != null && view.getCurrentSession() == active.terminal) return;

        view.stopTextSelectionMode();
        view.attachSession(null);
        clearModifiers();
        boolean starting = active == null;
        try {
            if (starting) active = new ShellSession(this, fallbackMessage);
            active.client = this;
            view.setTextSize(textPixels(active.sizeSp));
            applyFont();
            view.attachSession(active.terminal);
            if (starting) startForegroundService(new Intent(this, SessionService.class));
        } catch (IOException | RuntimeException | LinkageError error) {
            android.util.Log.e("Terminal", getString(R.string.startup_error), error);
            if (active != null) {
                active.client = null;
                if (active.terminal.getPid() > 0) active.terminal.finishIfRunning();
                active = null;
            }
            startError = true;
            view.attachSession(null);
            invalidateOptionsMenu();
            new AlertDialog.Builder(this)
                    .setMessage(R.string.startup_error)
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
            return;
        }
        invalidateOptionsMenu();
        if (starting && runningSession() != null) maybeAskForNotifications();
    }

    private String startupFailure(ShellSession session) {
        String report = getString(R.string.startup_exit_fallback, session.terminal.getExitStatus());
        String output = session.failureOutput();
        if (output.isEmpty()) return report;
        return output.replace("\n", "\r\n") + "\r\n" + report;
    }

    private void maybeAskForNotifications() {
        SharedPreferences prefs = SettingsActivity.preferences(this);
        if (prefs.getBoolean(NOTIFICATIONS_ASKED, false)
                || getSystemService(NotificationManager.class).areNotificationsEnabled()) return;

        if (Build.VERSION.SDK_INT >= 33) {
            prefs.edit().putBoolean(NOTIFICATIONS_ASKED, true).apply();
            requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 0);
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.allow_notifications)
                .setMessage(R.string.allow_notifications_message)
                .setPositiveButton(R.string.open_settings, (dialog, which) -> {
                    prefs.edit().putBoolean(NOTIFICATIONS_ASKED, true).apply();
                    startActivity(SettingsActivity.notificationSettingsIntent(this));
                })
                .setNegativeButton(R.string.not_now,
                        (dialog, which) -> prefs.edit().putBoolean(NOTIFICATIONS_ASKED, true).apply())
                .setCancelable(false)
                .show();
    }

    static ShellSession runningSession() {
        return active != null && active.terminal.getPid() > 0 ? active : null;
    }

    static void onShellFinished(ShellSession session) {
        if (active != session) return;
        MainActivity activity = session.client;
        if (activity != null) activity.invalidateOptionsMenu();
        if (session.closeOnExit && !session.restartRequested && !session.startupFailed()) {
            // Forget the finished session even if no Activity is attached.
            session.client = null;
            active = null;
            if (activity != null) {
                activity.view.stopTextSelectionMode();
                activity.view.attachSession(null);
                activity.finish();
            }
        } else if (activity != null) {
            activity.view.post(activity::connect);
        }
    }

    @Override
    protected void onDestroy() {
        if (active != null && active.client == this) active.client = null;
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        finish();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(Menu.NONE, KEEP_SCREEN_ON, Menu.NONE, R.string.keep_screen_on).setCheckable(true);
        menu.add(Menu.NONE, KEEP_CPU_AWAKE, Menu.NONE, R.string.keep_cpu_awake).setCheckable(true);
        menu.add(Menu.NONE, KILL_PROCESS, Menu.NONE, R.string.kill_process);
        menu.add(Menu.NONE, RESET, Menu.NONE, R.string.reset_terminal);
        menu.add(Menu.NONE, RESTART, Menu.NONE, R.string.restart);
        menu.add(Menu.NONE, SETTINGS, Menu.NONE, R.string.settings);
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        SharedPreferences prefs = SettingsActivity.preferences(this);
        menu.findItem(KEEP_SCREEN_ON).setChecked(prefs.getBoolean(SettingsActivity.KEEP_SCREEN_ON, false));
        menu.findItem(KEEP_CPU_AWAKE).setChecked(prefs.getBoolean(SettingsActivity.KEEP_CPU_AWAKE, false));
        ShellSession running = runningSession();
        menu.findItem(KILL_PROCESS).setEnabled(running != null)
                .setTitle(running == null ? getText(R.string.kill_process)
                        : getString(R.string.kill_process_pid, running.terminal.getPid()));
        return super.onPrepareOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        switch (item.getItemId()) {
            case KEEP_SCREEN_ON:
                boolean keepScreenOn = togglePreference(SettingsActivity.KEEP_SCREEN_ON);
                applyKeepScreenOn(keepScreenOn);
                item.setChecked(keepScreenOn);
                return true;
            case KEEP_CPU_AWAKE:
                item.setChecked(togglePreference(SettingsActivity.KEEP_CPU_AWAKE));
                SessionService.onKeepCpuAwakeChanged();
                return true;
            case KILL_PROCESS:
                ShellSession running = runningSession();
                if (running != null) running.terminal.finishIfRunning();
                return true;
            case RESET:
                TerminalSession current = view.getCurrentSession();
                if (current != null) current.reset();
                return true;
            case RESTART:
                restartSession();
                return true;
            case SETTINGS:
                startActivity(new Intent(this, SettingsActivity.class));
                return true;
            default:
                return super.onOptionsItemSelected(item);
        }
    }

    private boolean togglePreference(String key) {
        SharedPreferences prefs = SettingsActivity.preferences(this);
        boolean enabled = !prefs.getBoolean(key, false);
        prefs.edit().putBoolean(key, enabled).apply();
        return enabled;
    }

    // "More…" in the vendored selection bar calls view.showContextMenu().
    @Override
    public void onCreateContextMenu(ContextMenu menu, View v, ContextMenu.ContextMenuInfo info) {
        super.onCreateContextMenu(menu, v, info);
        ClipboardManager clipboard = getSystemService(ClipboardManager.class);
        menu.add(Menu.NONE, SELECT_URL, Menu.NONE, R.string.select_url);
        menu.add(Menu.NONE, SHARE_TRANSCRIPT, Menu.NONE, R.string.share_transcript);
        menu.add(Menu.NONE, PASTE, Menu.NONE, R.string.paste)
                .setEnabled(clipboard != null && clipboard.hasPrimaryClip());
    }

    @Override
    public boolean onContextItemSelected(MenuItem item) {
        TerminalSession session = view.getCurrentSession();
        switch (item.getItemId()) {
            case SELECT_URL:
                selectUrl(transcript(session));
                return true;
            case SHARE_TRANSCRIPT:
                shareTranscript(transcript(session));
                return true;
            case PASTE:
                if (session != null && session.isRunning()) session.onPasteTextFromClipboard();
                return true;
            default:
                return super.onContextItemSelected(item);
        }
    }

    private String transcript(TerminalSession session) {
        TerminalEmulator emulator = session == null ? null : session.getEmulator();
        return emulator == null ? "" : emulator.getScreen().getTranscriptText();
    }

    private void selectUrl(String text) {
        LinkedHashSet<String> matches = new LinkedHashSet<>();
        Matcher matcher = URL_PATTERN.matcher(text);
        while (matcher.find()) {
            String url = matcher.group();
            int end = url.length();
            while (".,;:!?".indexOf(url.charAt(end - 1)) >= 0) end--;
            url = url.substring(0, end);
            if (url.endsWith("://")) continue;
            matches.remove(url);
            matches.add(url);
        }
        if (matches.isEmpty()) {
            Toast.makeText(this, R.string.no_url, Toast.LENGTH_SHORT).show();
            return;
        }

        ArrayList<String> newestFirst = new ArrayList<>(matches);
        Collections.reverse(newestFirst);
        String[] urls = newestFirst.toArray(new String[0]);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.select_url)
                .setItems(urls, (list, which) -> openUrl(urls[which]))
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        dialog.getListView().setOnItemLongClickListener((parent, row, position, id) -> {
            onCopyTextToClipboard(view.getCurrentSession(), urls[position]);
            Toast.makeText(this, R.string.url_copied, Toast.LENGTH_SHORT).show();
            return true;
        });
        dialog.show();
    }

    private void openUrl(String url) {
        Uri uri = Uri.parse(url.regionMatches(true, 0, "www.", 0, 4) ? "https://" + url : url).normalizeScheme();
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, uri));
        } catch (ActivityNotFoundException | FileUriExposedException error) {
            Toast.makeText(this, R.string.no_url_handler, Toast.LENGTH_SHORT).show();
        }
    }

    private void shareTranscript(String text) {
        text = text.trim();
        int start = text.length() - MAX_SHARED_LENGTH;
        if (start > 0) {
            if (Character.isSurrogatePair(text.charAt(start - 1), text.charAt(start))) start++;
            text = text.substring(start);
        }
        Intent send = new Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, text);
        startActivity(Intent.createChooser(send, getText(R.string.share_transcript)));
    }

    @Override
    public void onContextMenuClosed(Menu menu) {
        super.onContextMenuClosed(menu);
        view.onContextMenuClosed(menu);
    }

    private void restartSession() {
        startError = false;
        clearModifiers();
        if (active != null && active.terminal.isRunning()) {
            if (!active.restartRequested) {
                active.restartRequested = true;
                active.terminal.finishIfRunning();
            }
        } else {
            if (active != null) active.restartRequested = true;
            view.post(this::connect);
        }
    }

    /** Portrait: Termux's two rows. Landscape: all keys in one row. */
    private LinearLayout extraKeys(boolean oneRow) {
        LinearLayout keys = new LinearLayout(this);
        keys.setOrientation(LinearLayout.VERTICAL);
        keys.setBackgroundColor(getColor(R.color.key_row));
        if (oneRow) {
            LinearLayout row = new LinearLayout(this);
            keys.addView(row, new LinearLayout.LayoutParams(-1, dp(40)));
            addSpecialKey(row, R.string.esc, R.string.esc, KeyEvent.KEYCODE_ESCAPE);
            addSpecialKey(row, R.string.tab, R.string.tab_key, KeyEvent.KEYCODE_TAB);
            ctrl = modifier(row, R.string.ctrl);
            alt = modifier(row, R.string.alt);
            addCharacterKey(row, R.string.slash, R.string.slash_key, '/');
            addCharacterKey(row, R.string.dash, R.string.dash_key, '-');
            addSpecialKey(row, R.string.home_key, R.string.home_key, KeyEvent.KEYCODE_MOVE_HOME);
            addSpecialKey(row, R.string.end_key, R.string.end_key, KeyEvent.KEYCODE_MOVE_END);
            addSpecialKey(row, R.string.pgup, R.string.page_up_key, KeyEvent.KEYCODE_PAGE_UP);
            addSpecialKey(row, R.string.pgdn, R.string.page_down_key, KeyEvent.KEYCODE_PAGE_DOWN);
            addSpecialKey(row, R.string.left, R.string.left_key, KeyEvent.KEYCODE_DPAD_LEFT);
            addSpecialKey(row, R.string.down, R.string.down_key, KeyEvent.KEYCODE_DPAD_DOWN);
            addSpecialKey(row, R.string.up, R.string.up_key, KeyEvent.KEYCODE_DPAD_UP);
            addSpecialKey(row, R.string.right, R.string.right_key, KeyEvent.KEYCODE_DPAD_RIGHT);
            return keys;
        }
        LinearLayout top = new LinearLayout(this);
        LinearLayout bottom = new LinearLayout(this);
        keys.addView(top, new LinearLayout.LayoutParams(-1, dp(40)));
        keys.addView(bottom, new LinearLayout.LayoutParams(-1, dp(40)));

        addSpecialKey(top, R.string.esc, R.string.esc, KeyEvent.KEYCODE_ESCAPE);
        addCharacterKey(top, R.string.slash, R.string.slash_key, '/');
        addCharacterKey(top, R.string.dash, R.string.dash_key, '-');
        addSpecialKey(top, R.string.home_key, R.string.home_key, KeyEvent.KEYCODE_MOVE_HOME);
        addSpecialKey(top, R.string.up, R.string.up_key, KeyEvent.KEYCODE_DPAD_UP);
        addSpecialKey(top, R.string.end_key, R.string.end_key, KeyEvent.KEYCODE_MOVE_END);
        addSpecialKey(top, R.string.pgup, R.string.page_up_key, KeyEvent.KEYCODE_PAGE_UP);

        addSpecialKey(bottom, R.string.tab, R.string.tab_key, KeyEvent.KEYCODE_TAB);
        ctrl = modifier(bottom, R.string.ctrl);
        alt = modifier(bottom, R.string.alt);
        addSpecialKey(bottom, R.string.left, R.string.left_key, KeyEvent.KEYCODE_DPAD_LEFT);
        addSpecialKey(bottom, R.string.down, R.string.down_key, KeyEvent.KEYCODE_DPAD_DOWN);
        addSpecialKey(bottom, R.string.right, R.string.right_key, KeyEvent.KEYCODE_DPAD_RIGHT);
        addSpecialKey(bottom, R.string.pgdn, R.string.page_down_key, KeyEvent.KEYCODE_PAGE_DOWN);
        return keys;
    }

    private ToggleButton modifier(LinearLayout row, int label) {
        ToggleButton button = new ToggleButton(this);
        button.setTextOn(getText(label));
        button.setTextOff(getText(label));
        button.setOnClickListener(v -> view.requestFocus());
        addButton(row, button, label, label);
        return button;
    }

    private void addSpecialKey(LinearLayout row, int label, int description, int keyCode) {
        Button button = new Button(this);
        button.setOnClickListener(v -> {
            if (!canType()) return;
            active.inputReceived();
            int modifiers = 0;
            if (readControlKey()) modifiers |= KeyHandler.KEYMOD_CTRL;
            if (readAltKey()) modifiers |= KeyHandler.KEYMOD_ALT;
            view.handleKeyCode(keyCode, modifiers);
            clearModifiers();
        });
        addButton(row, button, label, description);
    }

    private void addCharacterKey(LinearLayout row, int label, int description, int codePoint) {
        Button button = new Button(this);
        button.setOnClickListener(v -> {
            if (canType()) view.inputCodePoint(codePoint, false, false);
        });
        addButton(row, button, label, description);
    }

    private void addButton(LinearLayout row, Button button, int label, int description) {
        button.setText(label);
        button.setContentDescription(getText(description));
        button.setAllCaps(false);
        button.setSingleLine(true);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(0, 0, 0, 0);
        button.setAutoSizeTextTypeUniformWithConfiguration(8, 13, 1, TypedValue.COMPLEX_UNIT_SP);
        button.setBackgroundResource(R.drawable.extra_key);
        button.setBackgroundTintList(null);
        button.setTextColor(getColor(R.color.key_text));
        row.addView(button, new LinearLayout.LayoutParams(0, -1, 1));
    }

    private boolean canType() {
        view.requestFocus();
        if (view.getCurrentSession() == null || !view.getCurrentSession().isRunning()) {
            clearModifiers();
            return false;
        }
        view.stopTextSelectionMode();
        return true;
    }

    private void clearModifiers() {
        ctrl.setChecked(false);
        alt.setChecked(false);
    }

    @Override public boolean readControlKey() { return ctrl.isChecked(); }
    @Override public boolean readAltKey() { return alt.isChecked(); }
    @Override public boolean readShiftKey() { return false; }
    @Override public boolean readFnKey() { return false; }

    @Override
    public boolean onCodePoint(int codePoint, boolean ctrlDown, TerminalSession session) {
        // TerminalView has already read both modifiers for this code point.
        clearModifiers();
        if (session.isRunning()) {
            noteInput(session);
            return false;
        }
        // Some IMEs send Enter as text. TerminalView decodes CR/LF as Ctrl+M.
        if (codePoint == '\r' || codePoint == '\n' || (ctrlDown && (codePoint == 'm' || codePoint == 'M'))) {
            restartSession();
        }
        return true;
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event, TerminalSession session) {
        if ((keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) && !session.isRunning()) {
            if (event.getRepeatCount() == 0) restartSession();
            return true;
        }
        if (session.isRunning() && !event.isSystem() && !KeyEvent.isModifierKey(keyCode)) noteInput(session);
        return false;
    }

    private void noteInput(TerminalSession session) {
        if (active != null && active.terminal == session) active.inputReceived();
    }

    @Override public boolean onKeyUp(int keyCode, KeyEvent event) { return false; }
    @Override public boolean shouldBackButtonBeMappedToEscape() { return false; }
    @Override public boolean shouldEnforceCharBasedInput() { return true; }
    @Override public boolean shouldUseCtrlSpaceWorkaround() { return false; }
    @Override public boolean isTerminalViewSelected() { return view.hasFocus(); }
    @Override public void copyModeChanged(boolean copyMode) {}
    @Override public boolean onLongPress(MotionEvent event) { return false; }

    @Override
    public void onSingleTapUp(MotionEvent event) {
        getSystemService(InputMethodManager.class).showSoftInput(view, InputMethodManager.SHOW_IMPLICIT);
    }

    @Override
    public float onScale(float scale) {
        if (active == null) return 1;
        float next = Math.max(SettingsActivity.MIN_SIZE, Math.min(SettingsActivity.MAX_SIZE, active.sizeSp * scale));
        if (textPixels(next) == textPixels(active.sizeSp)) return scale;
        active.sizeSp = next;
        view.setTextSize(textPixels(next));
        view.invalidate();
        return 1;
    }

    private int textPixels(float sp) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, getResources().getDisplayMetrics()));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    public void onEmulatorSet() {
        int foreground = getColor(R.color.terminal_foreground);
        setDefaultColor(TextStyle.COLOR_INDEX_FOREGROUND, foreground);
        setDefaultColor(TextStyle.COLOR_INDEX_CURSOR, foreground);
        setDefaultColor(TextStyle.COLOR_INDEX_BACKGROUND, getColor(R.color.terminal_background));
        active.onEmulatorReady();
    }

    private void setDefaultColor(int index, int color) {
        int[] defaults = TerminalColors.COLOR_SCHEME.mDefaultColors;
        int[] current = active.terminal.getEmulator().mColors.mCurrentColors;
        if (current[index] == defaults[index]) current[index] = color;
        defaults[index] = color;
    }

    @Override
    public void onTextChanged(TerminalSession session) {
        if (view.getCurrentSession() == session) view.onScreenUpdated();
    }

    @Override public void onColorsChanged(TerminalSession session) { view.invalidate(); }

    @Override public void logError(String tag, String message) { SessionClient.super.logError(tag, message); }
    @Override public void logWarn(String tag, String message) { SessionClient.super.logWarn(tag, message); }
    @Override public void logInfo(String tag, String message) { SessionClient.super.logInfo(tag, message); }
    @Override public void logDebug(String tag, String message) { SessionClient.super.logDebug(tag, message); }
    @Override public void logVerbose(String tag, String message) { SessionClient.super.logVerbose(tag, message); }
    @Override public void logStackTrace(String tag, Exception error) { SessionClient.super.logStackTrace(tag, error); }
    @Override public void logStackTraceWithMessage(String tag, String message, Exception error) {
        SessionClient.super.logStackTraceWithMessage(tag, message, error);
    }

    @Override
    public void onCopyTextToClipboard(TerminalSession session, String text) {
        getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText(getText(R.string.app_name), text));
    }

    @Override
    public void onPasteTextFromClipboard(TerminalSession session) {
        ClipData clip = getSystemService(ClipboardManager.class).getPrimaryClip();
        if (clip != null && clip.getItemCount() > 0) {
            CharSequence text = clip.getItemAt(0).coerceToText(this);
            if (text != null) {
                if (session.isRunning()) noteInput(session);
                session.getEmulator().paste(text.toString());
            }
        }
    }
}
