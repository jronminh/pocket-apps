package local.term;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ToggleButton;

import com.termux.terminal.KeyHandler;
import com.termux.terminal.TerminalColors;
import com.termux.terminal.TerminalSession;
import com.termux.terminal.TextStyle;
import com.termux.view.TerminalView;
import com.termux.view.TerminalViewClient;

import java.io.IOException;

public final class MainActivity extends Activity implements TerminalViewClient, SessionClient {
    private static final int SETTINGS = 1;
    private static final int RESTART = 2;

    private static ShellSession active;
    private TerminalView view;
    private ToggleButton ctrl;
    private ToggleButton alt;
    private boolean startError;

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
        layout.addView(extraKeys(), new LinearLayout.LayoutParams(-1, dp(48)));
        setContentView(layout);
        view.requestFocus();
        view.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (!startError && view.getCurrentSession() == null) connect();
        });
    }

    private void connect() {
        if (isFinishing() || isDestroyed() || view.getWidth() == 0 || view.getHeight() == 0) return;
        boolean fallback = false;
        if (active != null && !active.terminal.isRunning()) {
            fallback = !active.restartRequested && active.failedToExec();
            if (active.restartRequested || fallback) {
                active.client = null;
                active = null;
            } else if (active.closeOnExit) {
                // Forget the finished session so the next launch starts a new one.
                active.client = null;
                active = null;
                finish();
                return;
            }
        }
        if (active != null && view.getCurrentSession() == active.terminal) return;

        view.stopTextSelectionMode();
        view.attachSession(null);
        clearModifiers();
        try {
            if (active == null) active = new ShellSession(this, fallback);
            active.client = this;
            view.setTextSize(textPixels(active.sizeSp));
            view.attachSession(active.terminal);
        } catch (IOException | RuntimeException | LinkageError error) {
            android.util.Log.e("Terminal", getString(R.string.startup_error), error);
            if (active != null) {
                active.client = null;
                if (active.terminal.getPid() > 0) active.terminal.finishIfRunning();
                active = null;
            }
            startError = true;
            view.attachSession(null);
            new AlertDialog.Builder(this)
                    .setMessage(R.string.startup_error)
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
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
        menu.add(Menu.NONE, SETTINGS, Menu.NONE, R.string.settings);
        menu.add(Menu.NONE, RESTART, Menu.NONE, R.string.restart);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == SETTINGS) {
            startActivity(new Intent(this, SettingsActivity.class));
            return true;
        }
        if (item.getItemId() == RESTART) {
            restartSession();
            return true;
        }
        return super.onOptionsItemSelected(item);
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

    private LinearLayout extraKeys() {
        LinearLayout row = new LinearLayout(this);
        row.setBackgroundColor(getColor(R.color.key_row));
        addSpecialKey(row, R.string.esc, R.string.esc, KeyEvent.KEYCODE_ESCAPE);
        ctrl = modifier(row, R.string.ctrl);
        alt = modifier(row, R.string.alt);
        addSpecialKey(row, R.string.tab, R.string.tab, KeyEvent.KEYCODE_TAB);
        addCharacterKey(row, R.string.dash, '-');
        addCharacterKey(row, R.string.slash, '/');
        addCharacterKey(row, R.string.pipe, '|');
        addSpecialKey(row, R.string.left, R.string.left_key, KeyEvent.KEYCODE_DPAD_LEFT);
        addSpecialKey(row, R.string.down, R.string.down_key, KeyEvent.KEYCODE_DPAD_DOWN);
        addSpecialKey(row, R.string.up, R.string.up_key, KeyEvent.KEYCODE_DPAD_UP);
        addSpecialKey(row, R.string.right, R.string.right_key, KeyEvent.KEYCODE_DPAD_RIGHT);
        return row;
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
            int modifiers = 0;
            if (readControlKey()) modifiers |= KeyHandler.KEYMOD_CTRL;
            if (readAltKey()) modifiers |= KeyHandler.KEYMOD_ALT;
            view.handleKeyCode(keyCode, modifiers);
            clearModifiers();
        });
        addButton(row, button, label, description);
    }

    private void addCharacterKey(LinearLayout row, int label, int codePoint) {
        Button button = new Button(this);
        button.setOnClickListener(v -> {
            if (canType()) view.inputCodePoint(codePoint, false, false);
        });
        addButton(row, button, label, label);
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
        float weight = label == R.string.ctrl ? 1.4f : 1f;
        row.addView(button, new LinearLayout.LayoutParams(0, -1, weight));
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
        if (session.isRunning()) return false;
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
        return false;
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

    @Override
    public void onSessionFinished(TerminalSession session) {
        if (active != null && active.terminal == session) view.post(this::connect);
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
            if (text != null) session.getEmulator().paste(text.toString());
        }
    }
}
