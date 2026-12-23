package local.pyrunner;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.TypedValue;
import android.view.ContextMenu;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.ToggleButton;

import com.termux.terminal.TerminalColors;
import com.termux.terminal.TerminalSession;
import com.termux.terminal.TextStyle;
import com.termux.view.TerminalView;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity implements TerminalClient {
    private static final int OPEN = 1;
    private static final int RUN_AGAIN = 2;
    private static final int STOP = 3;
    private static final int PASTE = 4;
    private static final int PICK = 1;
    private static final int STORAGE = 1;
    private static final String[] STORAGE_PERMISSIONS = {
            Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE};

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();

    // A script outlives the activity when Android recreates it. Main thread only.
    private static MainActivity front;
    private static Uri picked;
    private static Script script;
    private static TerminalSession session;
    /** Started once the running script has ended. */
    private static TerminalSession next;
    /** The last session that has shown its first line. */
    private static TerminalSession introduced;
    private static boolean preparing;
    private static String failure;
    private static float textSize = 14;

    private TerminalView view;
    private View start;
    private TextView message;
    private Button openButton;
    private ToggleButton ctrl;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        front = this;

        view = new TerminalView(this, null);
        view.setTerminalViewClient(this);
        view.setTextSize(textPixels());
        view.setFocusableInTouchMode(true);
        view.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        registerForContextMenu(view);

        LinearLayout terminal = new LinearLayout(this);
        terminal.setOrientation(LinearLayout.VERTICAL);
        terminal.addView(view, new LinearLayout.LayoutParams(-1, 0, 1));
        terminal.addView(keys(), new LinearLayout.LayoutParams(-1, dp(44)));

        message = new TextView(this);
        message.setGravity(Gravity.CENTER);
        message.setPadding(dp(24), 0, dp(24), dp(16));
        openButton = new Button(this);
        openButton.setText(R.string.open);
        openButton.setOnClickListener(v -> pick());
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER);
        column.addView(message);
        column.addView(openButton, new LinearLayout.LayoutParams(-2, -2));
        start = column;

        FrameLayout root = new FrameLayout(this);
        root.addView(terminal);
        root.addView(start);
        setContentView(root);

        // Unpack early, so that the first script starts sooner. Errors show when it is run.
        Context app = getApplicationContext();
        WORK.execute(() -> {
            try {
                PythonHome.prepare(app);
            } catch (IOException | RuntimeException error) {
                Log.e("PyRunner", "Cannot prepare Python", error);
            }
        });
        if (session != null) session.updateTerminalSessionClient(this);
        refresh();
        showFailure();
    }

    @Override
    protected void onDestroy() {
        if (front == this) front = null;
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        next = null;
        stop();
        session = null;
        script = null;
        picked = null;
        finish();
    }

    /** Shows the terminal if there is a script, otherwise the start screen. */
    private void refresh() {
        boolean terminal = session != null;
        view.setVisibility(terminal ? View.VISIBLE : View.INVISIBLE);
        start.setVisibility(terminal ? View.GONE : View.VISIBLE);
        message.setText(preparing ? R.string.preparing : R.string.intro);
        openButton.setEnabled(!preparing);
        if (terminal && view.getCurrentSession() != session) {
            view.stopTextSelectionMode();
            view.attachSession(session);
            view.requestFocus();
        }
        invalidateOptionsMenu();
    }

    private void pick() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*");
        try {
            startActivityForResult(intent, PICK);
        } catch (ActivityNotFoundException error) {
            Toast.makeText(this, R.string.no_picker, Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK || result != RESULT_OK || data == null || data.getData() == null) return;
        picked = data.getData();
        if (checkSelfPermission(STORAGE_PERMISSIONS[0]) == PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(STORAGE_PERMISSIONS[1]) == PackageManager.PERMISSION_GRANTED) {
            run();
        } else {
            requestPermissions(STORAGE_PERMISSIONS, STORAGE);
        }
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        // Without storage a copy of the script still runs.
        if (request == STORAGE) run();
    }

    private void run() {
        if (picked == null || preparing) return;
        preparing = true;
        refresh();
        Context app = getApplicationContext();
        Uri uri = picked;
        WORK.execute(() -> {
            try {
                PythonHome home = PythonHome.prepare(app);
                Script opened = Script.open(app, uri);
                String[] environment = environment(app, home);
                MAIN.post(() -> prepared(uri, opened, environment, app, null));
            } catch (IOException | RuntimeException error) {
                Log.e("PyRunner", "Cannot run the script", error);
                String text = error.getMessage() == null ? error.toString() : error.getMessage();
                MAIN.post(() -> prepared(uri, null, null, app, text));
            }
        });
    }

    private static void prepared(Uri uri, Script opened, String[] environment, Context app, String error) {
        preparing = false;
        if (uri.equals(picked)) {
            if (opened == null) {
                failure = error;
            } else {
                // Android moves this folder with each update, so ask every time.
                String python = new File(app.getApplicationInfo().nativeLibraryDir, "libpython_main.so").getPath();
                script = opened;
                next = new TerminalSession(python, opened.file.getParent(),
                        new String[]{python, opened.file.getPath()}, environment, null, front);
                if (isRunning()) stop();
                else startNext();
            }
        }
        if (front != null) {
            front.refresh();
            front.showFailure();
        }
    }

    private static String[] environment(Context app, PythonHome home) throws IOException {
        File user = new File(app.getFilesDir(), "home");
        if (!user.isDirectory() && !user.mkdirs()) throw new IOException("Cannot create " + user);
        Map<String, String> values = new HashMap<>(System.getenv());
        values.put("PYTHONHOME", home.root.getPath());
        // Python's extension modules look for libssl_python.so and others by name.
        values.put("LD_LIBRARY_PATH", app.getApplicationInfo().nativeLibraryDir);
        values.put("SSL_CERT_FILE", home.certificates.getPath());
        values.put("HOME", user.getPath());
        values.put("TMPDIR", app.getCacheDir().getPath());
        values.put("TERM", "xterm-256color");
        values.put("LANG", "C.UTF-8");
        String[] result = new String[values.size()];
        int i = 0;
        for (Map.Entry<String, String> value : values.entrySet()) result[i++] = value.getKey() + "=" + value.getValue();
        return result;
    }

    private static void startNext() {
        if (next == null) return;
        session = next;
        next = null;
        // The process starts when a view gives the session a size.
        if (front != null) {
            session.updateTerminalSessionClient(front);
            front.refresh();
        }
    }

    private void showFailure() {
        if (failure == null) return;
        String text = getString(R.string.failed, failure);
        failure = null;
        new AlertDialog.Builder(this).setMessage(text).setPositiveButton(android.R.string.ok, null).show();
    }

    private static boolean isRunning() {
        // Before it starts the pid is 0, and killing 0 would end this app.
        return session != null && session.getPid() > 0;
    }

    private static void stop() {
        if (isRunning()) session.finishIfRunning();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(Menu.NONE, OPEN, Menu.NONE, R.string.open);
        menu.add(Menu.NONE, RUN_AGAIN, Menu.NONE, R.string.run_again);
        menu.add(Menu.NONE, STOP, Menu.NONE, R.string.stop);
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        menu.findItem(OPEN).setEnabled(!preparing);
        menu.findItem(RUN_AGAIN).setEnabled(script != null && !preparing);
        menu.findItem(STOP).setEnabled(isRunning());
        return super.onPrepareOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        switch (item.getItemId()) {
            case OPEN: pick(); return true;
            case RUN_AGAIN: run(); return true;
            case STOP: stop(); return true;
            default: return super.onOptionsItemSelected(item);
        }
    }

    // "More…" in the vendored selection bar opens this menu.
    @Override
    public void onCreateContextMenu(ContextMenu menu, View v, ContextMenu.ContextMenuInfo info) {
        super.onCreateContextMenu(menu, v, info);
        menu.add(Menu.NONE, PASTE, Menu.NONE, R.string.paste)
                .setEnabled(getSystemService(ClipboardManager.class).hasPrimaryClip());
    }

    @Override
    public boolean onContextItemSelected(MenuItem item) {
        if (item.getItemId() != PASTE) return super.onContextItemSelected(item);
        if (isRunning()) onPasteTextFromClipboard(session);
        return true;
    }

    @Override
    public void onContextMenuClosed(Menu menu) {
        super.onContextMenuClosed(menu);
        view.onContextMenuClosed(menu);
    }

    private LinearLayout keys() {
        LinearLayout row = new LinearLayout(this);
        row.setBackgroundColor(getColor(R.color.key_row));
        addKey(row, new Button(this), R.string.tab, R.string.tab_key, () -> press(KeyEvent.KEYCODE_TAB));
        ctrl = new ToggleButton(this);
        ctrl.setTextOn(getText(R.string.ctrl));
        ctrl.setTextOff(getText(R.string.ctrl));
        addKey(row, ctrl, R.string.ctrl, R.string.ctrl, () -> view.requestFocus());
        addKey(row, new Button(this), R.string.interrupt, R.string.interrupt_key, () -> {
            if (isRunning()) session.write(new byte[]{3}, 0, 1);
        });
        addKey(row, new Button(this), R.string.left, R.string.left_key, () -> press(KeyEvent.KEYCODE_DPAD_LEFT));
        addKey(row, new Button(this), R.string.down, R.string.down_key, () -> press(KeyEvent.KEYCODE_DPAD_DOWN));
        addKey(row, new Button(this), R.string.up, R.string.up_key, () -> press(KeyEvent.KEYCODE_DPAD_UP));
        addKey(row, new Button(this), R.string.right, R.string.right_key, () -> press(KeyEvent.KEYCODE_DPAD_RIGHT));
        return row;
    }

    private void addKey(LinearLayout row, Button button, int label, int description, Runnable action) {
        button.setText(label);
        button.setContentDescription(getText(description));
        button.setAllCaps(false);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(0, 0, 0, 0);
        button.setBackgroundResource(R.drawable.extra_key);
        button.setBackgroundTintList(null);
        button.setTextColor(getColor(R.color.key_text));
        button.setOnClickListener(v -> action.run());
        row.addView(button, new LinearLayout.LayoutParams(0, -1, 1));
    }

    private void press(int keyCode) {
        view.requestFocus();
        if (isRunning()) view.handleKeyCode(keyCode, 0);
        ctrl.setChecked(false);
    }

    @Override public boolean readControlKey() { return ctrl.isChecked(); }
    @Override public boolean isTerminalViewSelected() { return view.hasFocus(); }

    @Override
    public boolean onCodePoint(int codePoint, boolean ctrlDown, TerminalSession current) {
        // TerminalView has already read the key for this character.
        ctrl.setChecked(false);
        if (current.isRunning()) return false;
        // Some keyboards send Enter as text, which TerminalView decodes as Ctrl+M.
        if (codePoint == '\r' || codePoint == '\n' || (ctrlDown && (codePoint == 'm' || codePoint == 'M'))) run();
        return true;
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event, TerminalSession current) {
        if ((keyCode != KeyEvent.KEYCODE_ENTER && keyCode != KeyEvent.KEYCODE_NUMPAD_ENTER) || current.isRunning()) return false;
        if (event.getRepeatCount() == 0) run();
        return true;
    }

    @Override
    public void onSingleTapUp(MotionEvent event) {
        getSystemService(InputMethodManager.class).showSoftInput(view, InputMethodManager.SHOW_IMPLICIT);
    }

    @Override
    public float onScale(float scale) {
        int before = textPixels();
        float old = textSize;
        textSize = Math.max(6, Math.min(40, textSize * scale));
        if (textPixels() == before) {
            textSize = old;
            return scale;
        }
        view.setTextSize(textPixels());
        view.invalidate();
        return 1;
    }

    @Override
    public void onEmulatorSet() {
        int foreground = getColor(R.color.terminal_foreground);
        setColor(TextStyle.COLOR_INDEX_FOREGROUND, foreground);
        setColor(TextStyle.COLOR_INDEX_CURSOR, foreground);
        setColor(TextStyle.COLOR_INDEX_BACKGROUND, getColor(R.color.terminal_background));
        invalidateOptionsMenu();
        // This is also called after each change of size.
        if (session == introduced) return;
        introduced = session;
        if (script != null && script.copy) {
            byte[] notice = (getString(R.string.running_copy) + "\r\n").getBytes(StandardCharsets.UTF_8);
            session.getEmulator().append(notice, notice.length);
        }
    }

    private void setColor(int index, int color) {
        TerminalColors.COLOR_SCHEME.mDefaultColors[index] = color;
        session.getEmulator().mColors.mCurrentColors[index] = color;
    }

    @Override
    public void onTextChanged(TerminalSession changed) {
        if (view.getCurrentSession() == changed) view.onScreenUpdated();
    }

    @Override
    public void onSessionFinished(TerminalSession finished) {
        if (finished != session) return;
        if (next != null) startNext();
        else if (front != null) front.invalidateOptionsMenu();
    }

    @Override public void onColorsChanged(TerminalSession changed) { view.invalidate(); }

    @Override
    public void onCopyTextToClipboard(TerminalSession source, String text) {
        getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText(getText(R.string.app_name), text));
    }

    @Override
    public void onPasteTextFromClipboard(TerminalSession target) {
        ClipData clip = getSystemService(ClipboardManager.class).getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0) return;
        CharSequence text = clip.getItemAt(0).coerceToText(this);
        if (text != null) target.getEmulator().paste(text.toString());
    }

    private int textPixels() {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, textSize, getResources().getDisplayMetrics()));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
