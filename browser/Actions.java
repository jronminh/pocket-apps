package local.browser;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.URLUtil;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.ListPopupWindow;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;

/** Page actions use the WebView that was active when the menu opened. */
final class Actions {
    private static void icon(View row, int id, boolean enabled, ListPopupWindow popup, Runnable action) {
        View button = row.findViewById(id);
        button.setEnabled(enabled);
        button.setAlpha(enabled ? 1f : 0.35f);
        button.setTooltipText(button.getContentDescription());
        button.setOnClickListener(v -> { popup.dismiss(); action.run(); });
    }

    private static final class Items extends BaseAdapter {
        final Browser browser;
        final ListPopupWindow popup;
        final ArrayList<View> rows = new ArrayList<>();

        Items(Browser browser, ListPopupWindow popup) {
            this.browser = browser;
            this.popup = popup;
        }

        public int getCount() { return rows.size(); }
        public View getItem(int position) { return rows.get(position); }
        public long getItemId(int position) { return position; }
        public View getView(int position, View recycled, ViewGroup parent) { return getItem(position); }

        LinearLayout add(int title, Runnable action) {
            LinearLayout row = (LinearLayout) browser.getLayoutInflater().inflate(R.layout.tab, null);
            row.setBackgroundColor(browser.getColor(R.color.surface));
            row.setMinimumHeight(Math.round(48 * browser.getResources().getDisplayMetrics().density));
            row.findViewById(R.id.close).setVisibility(View.GONE);
            ((TextView) row.findViewById(R.id.title)).setText(title);
            row.setOnClickListener(v -> { popup.dismiss(); action.run(); });
            rows.add(row);
            return row;
        }
    }

    static void show(Browser b, WebView web) {
        ListPopupWindow popup = b.popup(b.findViewById(R.id.menu));
        Items menu = new Items(b, popup);
        // An error page offers no page actions: the WebView below may hold another page.
        String url = web == null || PageState.of(web).failed != null ? null : web.getUrl();
        if (web != null) {
            View icons = b.getLayoutInflater().inflate(R.layout.action_icons, null);
            icon(icons, R.id.back, b.canGoBack(), popup, () -> { b.focusPage(); b.goBack(); });
            icon(icons, R.id.forward, web.canGoForward(), popup, () -> { b.focusPage(); web.goForward(); });
            b.bindReload(icons.findViewById(R.id.reload));
            menu.rows.add(icons);
        }
        if (URLUtil.isNetworkUrl(url)) {
            menu.add(R.string.pin_home, () -> b.pinPage(web));
            menu.add(R.string.find_page, () -> find(b, web));
            WebSettings settings = web.getSettings();
            boolean desktop = !settings.getUserAgentString().contains("Android");
            LinearLayout desktopRow = menu.add(R.string.desktop_site, () -> {
                String ua = settings.getUserAgentString();
                settings.setUserAgentString(desktop ? null : ua
                        .replaceFirst("\\([^)]*Android[^)]*\\)", "(X11; Linux x86_64)")
                        .replace(" Mobile", ""));
                web.reload();
            });
            CheckBox check = new CheckBox(b);
            check.setChecked(desktop);
            check.setClickable(false);
            check.setFocusable(false);
            desktopRow.addView(check, Math.round(48 * b.getResources().getDisplayMetrics().density), -1);
            menu.add(R.string.open_in, () -> {
                Intent view = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                launch(b, Intent.createChooser(view, b.getString(R.string.open_in))
                        .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, new ComponentName[]{b.getComponentName()}));
            });
        }
        menu.add(R.string.settings, b::openSettings);
        menu.add(R.string.exit, b::exitSession);
        popup.setAdapter(menu);
        popup.show();
    }

    static boolean longPress(Browser b, WebView web) {
        WebView.HitTestResult hit = web.getHitTestResult();
        if (hit.getType() == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) {
            // For a linked image getExtra() returns the image source, not the link.
            Handler handler = new Handler(Looper.getMainLooper(), message -> {
                link(b, web, message.getData().getString("url"));
                return true;
            });
            web.requestFocusNodeHref(handler.obtainMessage());
            return true;
        }
        return hit.getType() == WebView.HitTestResult.SRC_ANCHOR_TYPE && link(b, web, hit.getExtra());
    }

    private static boolean link(Browser b, WebView web, String url) {
        if (!URLUtil.isNetworkUrl(url) || !web.isShown() || b.isFinishing() || b.isDestroyed()) return false;
        String[] entries = {b.getString(R.string.open_tab), b.getString(R.string.copy_link),
                b.getString(R.string.share_link)};
        new AlertDialog.Builder(b).setTitle(url).setItems(entries, (d, index) -> {
            if (index == 0) b.newTab(url);
            else if (index == 1) copy(b, url);
            else share(b, url);
        }).show();
        return true;
    }

    private static void copy(Browser b, String url) {
        b.getSystemService(ClipboardManager.class).setPrimaryClip(
                ClipData.newPlainText(b.getString(R.string.copy_link), url));
        if (android.os.Build.VERSION.SDK_INT < 33)
            Toast.makeText(b, R.string.link_copied, Toast.LENGTH_SHORT).show();
    }

    static void share(Browser b, String url) {
        launch(b, Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, url), null));
    }

    private static void launch(Browser b, Intent intent) {
        try {
            b.startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(b, R.string.unsupported, Toast.LENGTH_SHORT).show();
        }
    }

    private static void find(Browser b, WebView web) {
        Dialog dialog = new Dialog(b);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout row = new LinearLayout(b);
        row.setGravity(Gravity.CENTER_VERTICAL);
        EditText query = new EditText(b);
        query.setHint(R.string.find_page);
        query.setSingleLine();
        query.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        query.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        row.addView(query, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        TextView count = new TextView(b);
        row.addView(count);
        Button previous = button(row, "↑", R.string.previous_match);
        Button next = button(row, "↓", R.string.next_match);
        button(row, "×", android.R.string.cancel).setOnClickListener(v -> dialog.dismiss());
        previous.setOnClickListener(v -> web.findNext(false));
        next.setOnClickListener(v -> web.findNext(true));
        web.setFindListener((index, total, done) -> {
            if (done) count.setText(b.getString(R.string.matches, total == 0 ? 0 : index + 1, total));
        });
        query.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int n, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int n) {}
            public void afterTextChanged(Editable text) {
                count.setText("");
                if (text.length() == 0) web.clearMatches();
                else web.findAllAsync(text.toString());
            }
        });
        query.setOnEditorActionListener((v, action, event) -> {
            b.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(v.getWindowToken(), 0);
            return true;
        });
        dialog.setOnDismissListener(d -> {
            web.setFindListener(null);
            web.clearMatches();
        });
        dialog.setContentView(row);
        Window window = dialog.getWindow();
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.setGravity(Gravity.BOTTOM);
        window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        query.requestFocus();
        dialog.show();
    }

    private static Button button(LinearLayout row, String symbol, int description) {
        Button button = new Button(row.getContext(), null, android.R.attr.borderlessButtonStyle);
        button.setText(symbol);
        button.setContentDescription(row.getContext().getString(description));
        int size = Math.round(48 * row.getResources().getDisplayMetrics().density);
        button.setPadding(0, 0, 0, 0);
        row.addView(button, size, size);
        return button;
    }
}
