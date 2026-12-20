package local.browser;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.role.RoleManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.os.Bundle;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.webkit.WebView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.Toolbar;

/** A separate screen keeps settings out of the WebView history. */
public final class SettingsActivity extends Activity {
    private SharedPreferences prefs;
    private LinearLayout list;
    private TextView defaultSummary;

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(Options.themed(base));
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = Options.prefs(this);
        LinearLayout root = column();
        root.setBackgroundColor(getColor(R.color.surface));
        Toolbar bar = new Toolbar(this);
        bar.setTitle(R.string.settings);
        bar.setTitleTextColor(getColor(R.color.text));
        bar.setNavigationIcon(R.drawable.settings_back);
        bar.setNavigationContentDescription(R.string.settings_back);
        bar.setNavigationOnClickListener(v -> finish());
        bar.setElevation(dp(2));
        bar.setBackgroundColor(getColor(R.color.surface));
        root.addView(bar, -1, dp(56));
        ScrollView scroll = new ScrollView(this);
        scroll.setId(android.R.id.list);
        list = column();
        list.setPadding(0, 0, 0, dp(24));
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);

        heading(R.string.settings_general);
        choice(R.string.settings_search, R.array.settings_engines, "search");
        choice(R.string.settings_theme, R.array.settings_themes, "theme");
        defaultSummary = row(R.string.settings_default, v -> openDefaults());

        heading(R.string.settings_browsing);
        toggle(R.string.settings_hide, "hide", true);
        toggle(R.string.settings_full, "full", false);
        toggle(R.string.settings_external, "external", true);

        heading(R.string.settings_privacy);
        toggle(R.string.settings_clear_exit, "clear", true);
        toggle(R.string.settings_block, "block", true);
        toggle(R.string.settings_js, "js", true);
        TextView clear = label(R.string.settings_clear, 16, R.color.accent);
        clear.setOnClickListener(v -> confirmClear());
        addRow(clear);

        heading(R.string.settings_about);
        TextView version = row(R.string.settings_browser, null);
        try {
            version.setText(getPackageManager().getPackageInfo(getPackageName(), 0).versionName);
        } catch (PackageManager.NameNotFoundException e) {
            version.setText(R.string.settings_unavailable);
        }
        PackageInfo provider = WebView.getCurrentWebViewPackage();
        TextView webView = row(R.string.settings_webview, null);
        if (provider == null) webView.setText(R.string.settings_unavailable);
        else webView.setText(provider.versionName);
    }

    @Override
    protected void onResume() {
        super.onResume();
        RoleManager roles = getSystemService(RoleManager.class);
        defaultSummary.setText(roles != null && roles.isRoleHeld(RoleManager.ROLE_BROWSER)
                ? R.string.settings_is_default : R.string.settings_choose_default);
    }

    private void openDefaults() {
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.settings_unavailable, Toast.LENGTH_SHORT).show();
        }
    }

    private void confirmClear() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.settings_clear)
                .setMessage(R.string.settings_confirm)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.settings_clear_now, (dialog, which) -> {
                    setResult(RESULT_OK);
                    finish();
                }).show();
    }

    private void choice(int title, int options, String key) {
        String[] values = getResources().getStringArray(options);
        int selected = prefs.getInt(key, 0);
        TextView summary = row(title, null);
        summary.setText(values[selected]);
        View container = (View) summary.getParent();
        container.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle(title)
                .setSingleChoiceItems(values, prefs.getInt(key, 0), (dialog, index) -> {
                    dialog.dismiss();
                    if (index == prefs.getInt(key, 0)) return;
                    prefs.edit().putInt(key, index).apply();
                    summary.setText(values[index]);
                    if ("theme".equals(key)) recreate();
                })
                .setNegativeButton(android.R.string.cancel, null).show());
    }

    private void toggle(int title, String key, boolean fallback) {
        Switch control = new Switch(this);
        control.setText(title);
        control.setTextSize(16);
        control.setTextColor(getColor(R.color.text));
        control.setSwitchPadding(dp(16));
        control.setChecked(prefs.getBoolean(key, fallback));
        control.setOnCheckedChangeListener((button, checked) ->
                prefs.edit().putBoolean(key, checked).apply());
        addRow(control);
    }

    private void heading(int title) {
        TextView heading = label(title, 14, R.color.accent);
        heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        heading.setAccessibilityHeading(true);
        heading.setPadding(dp(20), dp(20), dp(20), dp(6));
        list.addView(heading);
    }

    private TextView row(int title, View.OnClickListener action) {
        LinearLayout row = column();
        row.addView(label(title, 16, R.color.text));
        TextView summary = label(0, 14, R.color.text_dim);
        summary.setPadding(0, dp(2), 0, 0);
        row.addView(summary);
        if (action != null) row.setOnClickListener(action);
        addRow(row);
        return summary;
    }

    private void addRow(View view) {
        TypedValue value = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, value, true);
        view.setBackgroundResource(value.resourceId);
        view.setMinimumHeight(dp(52));
        view.setPadding(dp(20), dp(10), dp(20), dp(10));
        list.addView(view, -1, -2);
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    private TextView label(int title, int size, int color) {
        TextView label = new TextView(this);
        if (title != 0) label.setText(title);
        label.setTextSize(size);
        label.setGravity(Gravity.CENTER_VERTICAL);
        label.setTextColor(getColor(color));
        return label;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
