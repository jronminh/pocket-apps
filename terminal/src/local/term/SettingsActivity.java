package local.term;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.function.Predicate;

public final class SettingsActivity extends Activity {
    static final String STARTUP = "startup";
    static final String INITIAL = "initial";
    static final String TERM = "term";
    static final String HOME = "home";
    static final String SOURCE_MKSHRC = "source_mkshrc";
    static final String CLOSE_ON_EXIT = "close_on_exit";
    static final String TEXT_SIZE = "text_size";
    static final String KEEP_SCREEN_ON = "keep_screen_on";
    static final String KEEP_CPU_AWAKE = "keep_cpu_awake";

    static final String DEFAULT_STARTUP = "sh";
    static final String DEFAULT_TERM = "xterm-256color";
    static final int DEFAULT_SIZE = 14;
    static final int MIN_SIZE = 8;
    static final int MAX_SIZE = 36;

    static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("terminal", MODE_PRIVATE);
    }

    static Intent notificationSettingsIntent(Context context) {
        return new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.getPackageName());
    }

    private SharedPreferences prefs;
    private LinearLayout form;
    private TextView notificationsSummary;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getActionBar().setTitle(R.string.settings);
        getActionBar().setDisplayHomeAsUpEnabled(true);
        prefs = preferences(this);
        ScrollView scroll = new ScrollView(this);
        form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(0, 0, 0, dp(16));
        scroll.addView(form);

        addGroup(R.string.shell_group);
        TextView note = new TextView(this, null, android.R.attr.textAppearanceSmall);
        note.setText(R.string.next_session);
        note.setPadding(dp(16), 0, dp(16), dp(4));
        form.addView(note);

        addTextPreference(R.string.startup_command, STARTUP, DEFAULT_STARTUP, DEFAULT_STARTUP, false);
        addTextPreference(R.string.initial_command, INITIAL, "", getText(R.string.none), false);
        addSwitchPreference(R.string.source_mkshrc, SOURCE_MKSHRC, true);
        addTextPreference(R.string.home_variable, HOME, "", getDir("home", MODE_PRIVATE).getAbsolutePath(), true);

        addGroup(R.string.terminal_group);
        addTextPreference(R.string.term_variable, TERM, DEFAULT_TERM, DEFAULT_TERM, true);
        addTextSizePreference();
        addSwitchPreference(R.string.close_on_exit, CLOSE_ON_EXIT, true);
        LinearLayout notifications = addRow(R.string.notifications);
        notificationsSummary = addSummary(notifications);
        notifications.setOnClickListener(v -> startActivity(notificationSettingsIntent(this)));
        setContentView(scroll);
    }

    @Override
    protected void onResume() {
        super.onResume();
        boolean enabled = getSystemService(NotificationManager.class).areNotificationsEnabled();
        notificationsSummary.setText(enabled ? R.string.on : R.string.notifications_off);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void addGroup(int title) {
        TextView header = new TextView(this, null, android.R.attr.textAppearanceSmall);
        header.setText(title);
        header.setAllCaps(true);
        header.setAccessibilityHeading(true);
        header.setLetterSpacing(0.06f);
        header.setPadding(dp(16), dp(16), dp(16), dp(4));
        TypedValue accent = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.colorAccent, accent, true);
        header.setTextColor(accent.resourceId == 0 ? accent.data : getColor(accent.resourceId));
        form.addView(header);
    }

    private LinearLayout addRow(int title) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(72));
        row.setPadding(dp(16), dp(8), dp(16), dp(8));
        TypedValue background = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, background, true);
        row.setBackgroundResource(background.resourceId);
        form.addView(row, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        row.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
        TextView label = new TextView(this, null, android.R.attr.textAppearanceMedium);
        label.setText(title);
        labels.addView(label);
        return row;
    }

    private TextView addSummary(LinearLayout row) {
        LinearLayout labels = (LinearLayout) row.getChildAt(0);
        TextView summary = new TextView(this, null, android.R.attr.textAppearanceSmall);
        summary.setSingleLine(true);
        summary.setEllipsize(TextUtils.TruncateAt.END);
        labels.addView(summary);
        return summary;
    }

    private void addSwitchPreference(int title, String key, boolean defaultValue) {
        LinearLayout row = addRow(title);
        TextView summary = addSummary(row);
        Switch toggle = new Switch(this);
        toggle.setContentDescription(getText(title));
        toggle.setChecked(prefs.getBoolean(key, defaultValue));
        summary.setText(toggle.isChecked() ? R.string.on : R.string.off);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
        params.setMarginStart(dp(16));
        row.addView(toggle, params);
        row.getChildAt(0).setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        row.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.setOnClickListener(v -> toggle.performClick());
        row.setFocusable(false);
        toggle.setOnCheckedChangeListener((button, checked) -> {
            prefs.edit().putBoolean(key, checked).apply();
            summary.setText(checked ? R.string.on : R.string.off);
        });
    }

    private void addTextPreference(int title, String key, String defaultValue, CharSequence emptyLabel, boolean trim) {
        LinearLayout row = addRow(title);
        TextView summary = addSummary(row);
        String current = prefs.getString(key, defaultValue);
        summary.setText(current.isEmpty() ? emptyLabel : current);
        int inputType = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD;
        row.setOnClickListener(v -> editValue(title, prefs.getString(key, defaultValue), inputType, input -> {
            String value = input.getText().toString();
            if (trim) value = value.trim();
            prefs.edit().putString(key, value).apply();
            summary.setText(value.isEmpty() ? emptyLabel : value);
            return true;
        }));
    }

    private void addTextSizePreference() {
        LinearLayout row = addRow(R.string.text_size);
        TextView summary = addSummary(row);
        summary.setText(getString(R.string.text_size_value, prefs.getInt(TEXT_SIZE, DEFAULT_SIZE)));
        row.setOnClickListener(v -> editValue(R.string.text_size,
                Integer.toString(prefs.getInt(TEXT_SIZE, DEFAULT_SIZE)), InputType.TYPE_CLASS_NUMBER, input -> {
                    int size;
                    try {
                        size = Integer.parseInt(input.getText().toString().trim());
                    } catch (NumberFormatException ignored) {
                        size = 0;
                    }
                    if (size < MIN_SIZE || size > MAX_SIZE) {
                        input.setError(getString(R.string.text_size_error, MIN_SIZE, MAX_SIZE));
                        return false;
                    }
                    prefs.edit().putInt(TEXT_SIZE, size).apply();
                    summary.setText(getString(R.string.text_size_value, size));
                    return true;
                }));
    }

    private void editValue(int title, String value, int inputType, Predicate<EditText> save) {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(inputType);
        input.setText(value);
        input.setSelection(value.length());
        FrameLayout field = new FrameLayout(this);
        field.setPadding(dp(24), dp(8), dp(24), 0);
        field.addView(input, new FrameLayout.LayoutParams(-1, -2));
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(field)
                .setPositiveButton(android.R.string.ok, null)
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        input.requestFocus();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (save.test(input)) dialog.dismiss();
        });
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
