package local.browser;

import android.app.AlertDialog;
import android.app.Dialog;
import android.app.DownloadManager;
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
import android.view.Menu;
import android.view.MenuItem;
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
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

/** Page actions use the WebView that was active when the menu opened. */
final class Actions {
    private static MenuItem item(Menu menu, int title, boolean enabled, Runnable action) {
        return menu.add(title).setEnabled(enabled).setOnMenuItemClickListener(i -> {
            action.run();
            return true;
        });
    }

    static void show(Browser b, View anchor, WebView web) {
        PopupMenu popup = new PopupMenu(b, anchor, Gravity.END);
        Menu menu = popup.getMenu();
        String url = web.getUrl();
        boolean page = URLUtil.isNetworkUrl(url);
        WebSettings settings = web.getSettings();
        boolean desktop = !settings.getUserAgentString().contains("Android");
        item(menu, R.string.new_tab, true, () -> b.newTab(null));
        item(menu, R.string.forward, web.canGoForward(), web::goForward);
        item(menu, R.string.find_page, page, () -> find(b, web));
        item(menu, R.string.desktop_site, page, () -> {
            String ua = settings.getUserAgentString();
            settings.setUserAgentString(desktop ? null : ua
                    .replaceFirst("\\([^)]*Android[^)]*\\)", "(X11; Linux x86_64)")
                    .replace(" Mobile", ""));
            web.reload();
        }).setCheckable(true).setChecked(desktop);
        item(menu, R.string.copy_link, page, () -> copy(b, url));
        item(menu, R.string.share_link, page, () -> share(b, url));
        item(menu, R.string.open_in, page, () -> {
            Intent view = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            launch(b, Intent.createChooser(view, b.getString(R.string.open_in))
                    .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, new ComponentName[]{b.getComponentName()}));
        });
        item(menu, R.string.downloads, true, () -> launch(b, new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)));
        item(menu, R.string.exit, true, b::exitSession);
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

    private static void share(Browser b, String url) {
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
