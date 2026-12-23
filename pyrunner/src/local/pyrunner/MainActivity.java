package local.pyrunner;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.RelativeSizeSpan;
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
import android.widget.ScrollView;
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
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity implements TerminalClient {
    private static final int OPEN = 1;
    private static final int RUN_AGAIN = 2;
    private static final int STOP = 3;
    private static final int PASTE = 4;
    private static final int RECENT = 5;
    private static final int EXIT = 6;
    private static final int PICK = 1;
    private static final int FILES = 2;
    private static final int NOTIFY = 2;
    private static final String FILES_ASKED = "files_asked", NOTIFY_ASKED = "notify_asked";
    private static final int STORAGE = 1;
    private static final String[] STORAGE_PERMISSIONS = {
            Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE};

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    // Another app's provider may never answer, so it must not hold the only thread.
    private static final ExecutorService WORK = Executors.newCachedThreadPool();
    private static final int NAME_TIMEOUT = 3000;
    private static final int OFFER_DELAY = 700;

    // A script outlives the activity when Android recreates it. Main thread only.
    private static MainActivity front;
    /** Chosen, but storage permission is not settled yet. */
    private static Uri pending;
    private static boolean pendingOffered;
    /** Where the script on the screen came from. */
    private static Uri current;
    private static boolean currentOffered;
    private static Script script;
    private static TerminalSession session;
    /** Started once the running script has ended. */
    private static TerminalSession next;
    /** The last session that has shown its first line. */
    private static TerminalSession introduced;
    private static boolean preparing;
    /** Results of older preparations are ignored. */
    private static int preparation;
    private static String failure;
    /** A script from another app that waits for the answer to the question. */
    private static Uri offered;
    private static String offeredName;
    private static int offerNumber;
    private static float textSize = 14;

    private TerminalView view;
    private View start;
    private TextView message;
    private Button openButton;
    private LinearLayout recents;
    private AlertDialog offer;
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
        recents = new LinearLayout(this);
        recents.setOrientation(LinearLayout.VERTICAL);
        recents.setPadding(0, dp(16), 0, dp(16));
        column.addView(recents);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(column);
        start = scroll;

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
        if (state == null) receive(getIntent());
        showOffer();
        SharedPreferences asked = getPreferences(MODE_PRIVATE);
        if (Build.VERSION.SDK_INT >= 33 && !asked.getBoolean(NOTIFY_ASKED, false)) {
            asked.edit().putBoolean(NOTIFY_ASKED, true).apply();
            requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, NOTIFY);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        receive(intent);
    }

    @Override
    protected void onDestroy() {
        if (front == this) front = null;
        if (offer != null) offer.dismiss();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        // The first press keeps the output on the screen.
        if (preparing || isRunning()) stop();
        else exit();
    }

    private void exit() {
        stop();
        session = null;
        script = null;
        pending = null;
        current = null;
        offered = null;
        RunService.finished();
        finishAndRemoveTask();
    }

    /** Shows the terminal if there is a script, otherwise the start screen. */
    private void refresh() {
        boolean terminal = session != null;
        view.setVisibility(terminal ? View.VISIBLE : View.INVISIBLE);
        start.setVisibility(terminal ? View.GONE : View.VISIBLE);
        message.setText(preparing ? R.string.preparing : R.string.intro);
        if (!terminal) showRecents();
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
        if (request == FILES && pending != null) openPending();
        if (request != PICK || result != RESULT_OK || data == null || data.getData() == null) return;
        open(data.getData(), false);
    }

    private void open(Uri uri, boolean fromOffer) {
        pending = uri;
        pendingOffered = fromOffer;
        if (Script.hasStorage(this)) openPending();
        else if (Build.VERSION.SDK_INT < 30) requestPermissions(STORAGE_PERMISSIONS, STORAGE);
        else askForAllFiles();
    }

    /** Android 11 and later allow this only in the system settings. Asked once: without it a copy runs. */
    private void askForAllFiles() {
        SharedPreferences asked = getPreferences(MODE_PRIVATE);
        if (asked.getBoolean(FILES_ASKED, false)) {
            openPending();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.files_title)
                .setMessage(R.string.files_message)
                .setPositiveButton(R.string.files_settings, (dialog, which) -> {
                    asked.edit().putBoolean(FILES_ASKED, true).apply();
                    try {
                        startActivityForResult(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                Uri.fromParts("package", getPackageName(), null)), FILES);
                    } catch (ActivityNotFoundException error) {
                        openPending();
                    }
                })
                .setNegativeButton(R.string.files_copy, (dialog, which) -> {
                    asked.edit().putBoolean(FILES_ASKED, true).apply();
                    openPending();
                })
                .setOnCancelListener(dialog -> pending = null)
                .show();
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        // Without storage a copy of the script still runs. An empty answer means
        // that another request is still open.
        if (request == STORAGE && results.length > 0) openPending();
    }

    /** Another app can start this activity, so its script runs only after a question. */
    private void receive(Intent intent) {
        if (intent == null || !Intent.ACTION_VIEW.equals(intent.getAction())
                || (intent.getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return;
        Uri uri = intent.getData();
        if (uri == null || !"content".equals(uri.getScheme())) return;
        Context app = getApplicationContext();
        int number = ++offerNumber;
        WORK.execute(() -> {
            String name;
            try {
                name = Script.name(app, uri);
            } catch (RuntimeException error) {
                name = Script.UNKNOWN;
            }
            String shown = name;
            MAIN.post(() -> offer(number, uri, shown));
        });
        MAIN.postDelayed(() -> offer(number, uri, Script.UNKNOWN), NAME_TIMEOUT);
    }

    private static void offer(int number, Uri uri, String name) {
        // Only the first answer for the last intent counts.
        if (number != offerNumber) return;
        offerNumber++;
        offered = uri;
        offeredName = name;
        if (front != null) front.showOffer();
    }

    private void showOffer() {
        if (offered == null || isFinishing()) return;
        if (offer != null) offer.dismiss();
        Uri uri = offered;
        // The sender chooses the name, so it comes last.
        String text = getString(R.string.offer);
        if (isRunning()) text += "\n\n" + getString(R.string.offer_stops);
        text += "\n\n" + offeredName;
        offer = new AlertDialog.Builder(this)
                .setTitle(R.string.offer_title)
                .setMessage(text)
                .setPositiveButton(R.string.run, (dialog, which) -> {
                    offered = null;
                    open(uri, true);
                })
                .setNegativeButton(android.R.string.cancel, (dialog, which) -> offered = null)
                .setOnCancelListener(dialog -> offered = null)
                .create();
        offer.show();
        // Another app must not cover the question, or show it under a finger that is already tapping.
        Button run = offer.getButton(AlertDialog.BUTTON_POSITIVE);
        run.setEnabled(false);
        run.postDelayed(() -> run.setEnabled(true), OFFER_DELAY);
        run.setOnTouchListener((v, event) -> {
            if ((event.getFlags() & (MotionEvent.FLAG_WINDOW_IS_OBSCURED | MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED)) == 0) {
                return false;
            }
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                Toast.makeText(this, R.string.covered, Toast.LENGTH_LONG).show();
            }
            return true;
        });
    }

    private void showRecents() {
        recents.removeAllViews();
        List<Recents.Entry> entries = Recents.load(this);
        if (entries.isEmpty()) return;
        TextView title = new TextView(this);
        title.setText(R.string.recent);
        title.setAccessibilityHeading(true);
        title.setPadding(dp(24), dp(8), dp(24), dp(8));
        recents.addView(title);
        TypedValue ripple = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, ripple, true);
        for (Recents.Entry entry : entries) {
            TextView row = new TextView(this);
            row.setText(label(entry));
            row.setTextSize(16);
            row.setMinHeight(dp(48));
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(24), dp(8), dp(24), dp(8));
            row.setBackgroundResource(ripple.resourceId);
            row.setOnClickListener(v -> open(entry.uri, false));
            recents.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
    }

    private void chooseRecent() {
        List<Recents.Entry> entries = Recents.load(this);
        CharSequence[] labels = new CharSequence[entries.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = label(entries.get(i));
        new AlertDialog.Builder(this)
                .setTitle(R.string.recent)
                .setItems(labels, (dialog, which) -> open(entries.get(which).uri, false))
                .setNeutralButton(R.string.clear_recent, (dialog, which) -> {
                    Recents.clear(this);
                    refresh();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static CharSequence label(Recents.Entry entry) {
        SpannableStringBuilder label = new SpannableStringBuilder(entry.name);
        String folder = entry.folder();
        if (!folder.isEmpty()) {
            int from = label.length();
            label.append("\n").append(folder.replaceFirst("^/storage/emulated/0/", ""));
            label.setSpan(new RelativeSizeSpan(0.8f), from, label.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return label;
    }

    private void openPending() {
        if (pending == null) return;
        Uri uri = pending;
        pending = null;
        prepare(uri, pendingOffered, null);
    }

    private void runAgain() {
        if (current == null || preparing) return;
        // The answer was for this copy. The other app may send something else now.
        prepare(current, currentOffered, currentOffered && script.copy ? script : null);
    }

    private void prepare(Uri uri, boolean fromOffer, Script known) {
        preparing = true;
        int number = ++preparation;
        refresh();
        Context app = getApplicationContext();
        WORK.execute(() -> {
            try {
                PythonHome home = PythonHome.prepare(app);
                Script opened = known != null ? known : Script.open(app, uri);
                String[] environment = environment(app, home);
                MAIN.post(() -> prepared(number, uri, fromOffer, opened, environment, app, null));
            } catch (IOException | RuntimeException error) {
                Log.e("PyRunner", "Cannot run the script", error);
                String text = error.getMessage() == null ? error.toString() : error.getMessage();
                MAIN.post(() -> prepared(number, uri, fromOffer, null, null, app, text));
            }
        });
    }

    private static void prepared(int number, Uri uri, boolean fromOffer, Script opened,
            String[] environment, Context app, String error) {
        if (number != preparation) return;
        preparing = false;
        if (opened == null) {
            failure = error;
        } else {
            // Android moves this folder with each update, so ask every time.
            String python = new File(app.getApplicationInfo().nativeLibraryDir, "libpython_main.so").getPath();
            script = opened;
            current = opened.copy ? uri : Uri.fromFile(opened.file);
            currentOffered = fromOffer;
            // A later version of an offered copy would run without the question.
            if (!fromOffer || !opened.copy) Recents.add(app, uri, opened);
            next = new TerminalSession(python, opened.file.getParent(),
                    new String[]{python, opened.file.getPath()}, environment, null, front);
            if (isRunning()) session.finishIfRunning();
            else startNext();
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
        } else {
            // It starts when the app is opened again.
            RunService.finished();
        }
    }

    private void showFailure() {
        if (failure == null) return;
        String text = getString(R.string.failed, failure);
        failure = null;
        new AlertDialog.Builder(this).setMessage(text).setPositiveButton(android.R.string.ok, null).show();
    }

    /** For the service. */
    static TerminalSession runningSession() {
        return isRunning() ? session : null;
    }

    static String scriptName() {
        return script == null ? "" : script.file.getName();
    }

    private static boolean isRunning() {
        // Before it starts the pid is 0, and killing 0 would end this app.
        return session != null && session.getPid() > 0;
    }

    /** Stops the script and forgets the one that would follow. */
    private static void stop() {
        next = null;
        pending = null;
        preparation++;
        preparing = false;
        if (isRunning()) session.finishIfRunning();
        if (front != null) front.refresh();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(Menu.NONE, OPEN, Menu.NONE, R.string.open);
        menu.add(Menu.NONE, RECENT, Menu.NONE, R.string.recent);
        menu.add(Menu.NONE, RUN_AGAIN, Menu.NONE, R.string.run_again);
        menu.add(Menu.NONE, STOP, Menu.NONE, R.string.stop);
        menu.add(Menu.NONE, EXIT, Menu.NONE, R.string.exit);
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        menu.findItem(RECENT).setEnabled(!Recents.load(this).isEmpty());
        menu.findItem(RUN_AGAIN).setEnabled(script != null && !preparing);
        menu.findItem(STOP).setEnabled(preparing || isRunning());
        return super.onPrepareOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        switch (item.getItemId()) {
            case OPEN: pick(); return true;
            case RECENT: chooseRecent(); return true;
            case RUN_AGAIN: runAgain(); return true;
            case STOP: stop(); return true;
            case EXIT: exit(); return true;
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
        if (codePoint == '\r' || codePoint == '\n' || (ctrlDown && (codePoint == 'm' || codePoint == 'M'))) runAgain();
        return true;
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event, TerminalSession current) {
        if ((keyCode != KeyEvent.KEYCODE_ENTER && keyCode != KeyEvent.KEYCODE_NUMPAD_ENTER) || current.isRunning()) return false;
        if (event.getRepeatCount() == 0) runAgain();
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
        // The view can still change its size after the activity gave up the session.
        TerminalSession shown = view.getCurrentSession();
        if (shown == null || shown != session || shown.getEmulator() == null) return;
        int foreground = getColor(R.color.terminal_foreground);
        setColor(TextStyle.COLOR_INDEX_FOREGROUND, foreground);
        setColor(TextStyle.COLOR_INDEX_CURSOR, foreground);
        setColor(TextStyle.COLOR_INDEX_BACKGROUND, getColor(R.color.terminal_background));
        invalidateOptionsMenu();
        // This is also called after each change of size.
        if (session == introduced) return;
        introduced = session;
        RunService.start(getApplicationContext());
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
        // After Back there is no session, but the service still has to end.
        if (finished != session && session != null) return;
        if (next != null) {
            startNext();
            return;
        }
        RunService.finished();
        if (front != null) front.invalidateOptionsMenu();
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
