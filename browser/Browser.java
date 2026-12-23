package local.browser;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Bundle;
import android.os.Environment;
import android.text.format.Formatter;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.MimeTypeMap;
import android.webkit.SslErrorHandler;
import android.webkit.URLUtil;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ListPopupWindow;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;

/** Tabs live for one session. Site data retention is independent of pins and settings. */
public class Browser extends Activity {
    private static final int SETTINGS = 1;
    private SharedPreferences prefs;
    private int theme;
    private Home home;
    private View toolbar;
    private View error;
    private static final String APK = "application/vnd.android.package-archive";

    private final ArrayList<WebView> tabs = new ArrayList<>();
    private FrameLayout pages;
    private TextView count;
    private ImageButton reload;
    private ImageButton share;
    private ListPopupWindow picker;
    // A null active page means the shared native homepage, never a blank tab.
    private WebView web;
    private WebView returnTab;
    private String draft = "";
    private boolean ready;
    private boolean exiting;
    private final ArrayList<String> pending = new ArrayList<>();
    private EditText address;
    private ProgressBar progress;
    private AlertDialog ask;
    private View fullscreen;
    private WebChromeClient.CustomViewCallback fullscreenCallback;
    private int previousUi;

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(Options.themed(base));
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Options.initialize(this);
        prefs = Options.prefs(this);
        theme = prefs.getInt("theme", 0);
        setContentView(R.layout.main);
        toolbar = findViewById(R.id.toolbar);
        pages = findViewById(R.id.pages);
        home = new Home(this);
        pages.addView(home.view());
        count = findViewById(R.id.tabs);
        error = findViewById(R.id.error);
        findViewById(R.id.error_retry).setOnClickListener(v -> reloadPage());

        address = findViewById(R.id.address);
        share = findViewById(R.id.share);
        share.setOnClickListener(v -> {
            String url = address(web);
            if (URLUtil.isNetworkUrl(url)) Actions.share(this, url);
        });
        progress = findViewById(R.id.progress);

        address.setOnEditorActionListener((v, action, event) -> {
            String text = address.getText().toString().trim();
            if (!text.isEmpty()) open(toUrl(text));
            return true;
        });
        address.setOnFocusChangeListener((v, focused) -> {
            if (web == null) return;
            displayUrl(address(web));
            if (focused) address.selectAll();
        });
        count.setOnClickListener(v -> showTabs());
        count.setOnLongClickListener(v -> { newTab(null); return true; });
        findViewById(R.id.menu).setOnClickListener(v -> Actions.show(this, web));

        // Only a live activity recreation (e.g. theme change) can carry tabs across.
        Session previous = (Session) getLastNonConfigurationInstance();
        if (previous != null) {
            for (Bundle saved : previous.pages) {
                WebView page = createPage();
                tabs.add(page);
                pages.addView(page);
                if (!saved.isEmpty()) page.restoreState(saved);
                PageState.of(page).restore(saved);
                if (tabs.size() - 1 != previous.active) page.onPause();
            }
            ready = true;
            draft = previous.draft;
            if (previous.active < 0) {
                if (previous.last >= 0) returnTab = tabs.get(previous.last);
                showHome();
            } else showTab(tabs.get(previous.active));
            return;
        }
        String initial = state == null ? getIntent().getDataString() : null;
        if (URLUtil.isNetworkUrl(initial)) pending.add(initial);
        startSession(prefs.getBoolean("clear", true));
    }

    private static final class Session {
        final ArrayList<Bundle> pages = new ArrayList<>();
        int active, last;
        String draft;
    }

    @Override
    public Object onRetainNonConfigurationInstance() {
        if (exiting || !ready) return null;
        Session session = new Session();
        session.active = tabs.indexOf(web);
        session.last = tabs.indexOf(returnTab);
        session.draft = web == null ? address.getText().toString() : draft;
        for (WebView page : tabs) {
            Bundle saved = new Bundle();
            page.saveState(saved);
            PageState.of(page).save(saved);
            session.pages.add(saved);
        }
        return session;
    }

    private void startSession(boolean clear) {
        ready = false;
        showHome();
        if (clear) {
            address.setEnabled(false);
            count.setEnabled(false);
            home.view().setVisibility(View.GONE);
            findViewById(R.id.menu).setEnabled(false);
            clearSessionData();
            CookieManager.getInstance().removeAllCookies(done -> sessionReady());
        } else sessionReady();
    }

    private void sessionReady() {
        if (isDestroyed() || exiting) return;
        ready = true;
        address.setEnabled(true);
        count.setEnabled(true);
        findViewById(R.id.menu).setEnabled(true);
        if (pending.isEmpty()) {
            home.view().setVisibility(View.VISIBLE);
            focusAddress();
        } else {
            open(pending.get(0));
            for (int i = 1; i < pending.size(); i++) newTab(pending.get(i));
            pending.clear();
        }
        if (theme != prefs.getInt("theme", 0)) recreate();
    }

    void pinPage(WebView page) {
        home.pin(page);
    }

    void openSettings() {
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(address.getWindowToken(), 0);
        startActivityForResult(new Intent(this, SettingsActivity.class), SETTINGS);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != SETTINGS || exiting) return;
        if (result == RESULT_OK) {
            destroyTabs();
            startSession(true);
        } else if (theme != prefs.getInt("theme", 0)) {
            recreate();
        } else {
            for (WebView page : tabs) applyPreferences(page);
            if (web != null && !address.hasFocus()) displayUrl(address(web));
        }
    }

    private void applyPreferences(WebView page) {
        page.getSettings().setJavaScriptEnabled(prefs.getBoolean("js", true));
        CookieManager.getInstance().setAcceptThirdPartyCookies(page, !prefs.getBoolean("block", true));
    }

    private WebView createPage() {
        WebView page = new WebView(this);
        page.setTag(new PageState());
        page.setVisibility(View.INVISIBLE);
        page.setOnLongClickListener(v -> Actions.longPress(this, page));
        WebSettings s = page.getSettings();
        applyPreferences(page);
        page.setOnScrollChangeListener((v, x, y, oldX, oldY) -> {
            if (page != web || fullscreen != null || address.hasFocus() || !prefs.getBoolean("hide", true)) return;
            if (y <= 0 || y < oldY) toolbar.setVisibility(View.VISIBLE);
            else if (y > oldY && y > toolbar.getHeight()) toolbar.setVisibility(View.GONE);
        });
        s.setDomStorageEnabled(true);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        page.setWebViewClient(new Pages());
        page.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onShowCustomView(View view, CustomViewCallback callback) {
                if (web != page || fullscreen != null || isFinishing() || isDestroyed()) {
                    callback.onCustomViewHidden();
                    return;
                }
                fullscreen = view;
                fullscreenCallback = callback;
                View decor = getWindow().getDecorView();
                previousUi = decor.getSystemUiVisibility();
                view.setBackgroundColor(android.graphics.Color.BLACK);
                addContentView(view, new ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
                decor.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
                view.requestFocus();
            }

            @Override
            public void onHideCustomView() {
                if (page == web) leaveFullscreen();
            }

            @Override
            public void onProgressChanged(WebView view, int percent) {
                if (view == web) loading(percent);
            }
        });
        page.setDownloadListener((url, agent, disposition, type, size) ->
                askDownload(url, agent, disposition, type, size));

        return page;
    }

    private void loading(int percent) {
        boolean busy = percent < 100;
        progress.setProgress(percent);
        progress.setVisibility(busy ? View.VISIBLE : View.INVISIBLE);
        if (reload != null) updateReload(busy);
    }

    private void updateReload(boolean busy) {
        reload.setImageResource(busy ? R.drawable.stop : R.drawable.reload);
        String label = getString(busy ? R.string.stop : R.string.reload);
        reload.setContentDescription(label);
        reload.setTooltipText(label);
        reload.setEnabled(busy || address(web) != null);
        reload.setAlpha(reload.isEnabled() ? 1f : 0.35f);
    }

    void bindReload(ImageButton button) {
        reload = button;
        updateReload(progress.getVisibility() == View.VISIBLE);
        button.setOnClickListener(v -> {
            picker.dismiss();
            focusPage();
            if (progress.getVisibility() == View.VISIBLE) {
                web.stopLoading();
                loading(100);
                PageState state = PageState.of(web);
                if (!state.waiting) return;
                // Keep a page that is already there. A new tab has nothing to fall back on.
                state.waiting = false;
                if (state.current == null) state.stopped();
                showError();
                displayUrl(address(web));
            } else reloadPage();
        });
    }

    private static String address(WebView page) {
        return PageState.of(page).url(page);
    }

    /** Covers the active page with its error, if it has one. */
    private void showError() {
        PageState state = web == null ? null : PageState.of(web);
        boolean failed = state != null && state.failed != null;
        if (failed) {
            state.draw(error);
            toolbar.setVisibility(View.VISIBLE);
        }
        error.setVisibility(failed ? View.VISIBLE : View.GONE);
        // Also keeps WebView's own error text away from screen readers.
        if (web != null) web.setVisibility(failed ? View.INVISIBLE : View.VISIBLE);
    }

    private void failed(WebView page) {
        if (page != web) return;
        showError();
        if (!address.hasFocus()) displayUrl(address(page));
    }

    /** The error stays up until the retry gets an answer. */
    private void reloadPage() {
        PageState state = PageState.of(web);
        if (state.failed != null && !state.inHistory) web.loadUrl(state.failed);
        else web.reload();
    }

    boolean canGoBack() {
        return PageState.of(web).covers() || web.canGoBack();
    }

    void goBack() {
        PageState state = PageState.of(web);
        if (!state.covers()) {
            web.goBack();
            return;
        }
        web.stopLoading();
        state.loaded(state.current);
        showError();
        displayUrl(address(web));
    }

    private void displayUrl(String url) {
        boolean compact = !address.hasFocus() && URLUtil.isNetworkUrl(url);
        share.setVisibility(compact ? View.VISIBLE : View.GONE);
        Uri uri = compact ? Uri.parse(url) : null;
        String host = compact ? uri.getHost() : null;
        int icon = 0;
        if (host != null) {
            if (uri.getPort() >= 0) host += ":" + uri.getPort();
            icon = URLUtil.isHttpsUrl(url) && PageState.of(web).failed == null
                    && url.equals(PageState.of(web).current) && web.getCertificate() != null
                    ? R.drawable.lock : R.drawable.info;
        }
        address.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0);
        address.setText(host != null && !prefs.getBoolean("full", false) ? host : url);
    }

    void newTab(String url) {
        if (!ready || exiting) return;
        if (url == null) {
            if (web != null) showHome();
            return;
        }
        WebView page = createPage();
        tabs.add(page);
        pages.addView(page);
        showTab(page);
        loadPage(url);
    }

    private void pausePage() {
        // onPause alone can leave HTML audio playing in a hidden tab.
        web.evaluateJavascript("document.querySelectorAll('audio,video').forEach(m=>m.pause())", null);
        web.onPause();
        web.setVisibility(View.GONE);
    }

    private void showHome() {
        if (web != null) {
            returnTab = web;
            pausePage();
            web = null;
        }
        showError();
        toolbar.setVisibility(View.VISIBLE);
        home.view().setVisibility(View.VISIBLE);
        displayUrl(null);
        address.setText(draft);
        address.setSelection(draft.length());
        updateCount();
        loading(100);
        if (ready) focusAddress();
    }

    private void focusAddress() {
        address.requestFocus();
        address.post(() -> {
            if (address.hasFocus() && !exiting)
                getSystemService(InputMethodManager.class).showSoftInput(address, 0);
        });
    }

    private void showTab(WebView page) {
        if (web != page) {
            if (web != null) pausePage();
            else draft = address.getText().toString();
            web = page;
            web.onResume();
        }
        toolbar.setVisibility(View.VISIBLE);
        home.view().setVisibility(View.GONE);
        showError();
        updateCount();
        focusPage();
        displayUrl(address(web));
        loading(web.getProgress());
    }

    private void updateCount() {
        count.setVisibility(tabs.isEmpty() ? View.GONE : View.VISIBLE);
        count.setText(Integer.toString(tabs.size()));
        count.setContentDescription(getString(R.string.tabs, tabs.size()));
    }

    void focusPage() {
        (error.getVisibility() == View.VISIBLE ? error : web).requestFocus();
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(web.getWindowToken(), 0);
    }

    ListPopupWindow popup(View anchor) {
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(anchor.getWindowToken(), 0);
        if (picker != null) picker.dismiss();
        picker = new ListPopupWindow(this);
        picker.setAnchorView(anchor);
        // Both buttons are direct children of the toolbar. Align the popup with its top.
        picker.setVerticalOffset(-anchor.getBottom());
        picker.setDropDownGravity(Gravity.END);
        picker.setModal(true);
        picker.setInputMethodMode(ListPopupWindow.INPUT_METHOD_NOT_NEEDED);
        int width = pages.getWidth();
        int preferred = Math.round(180 * getResources().getDisplayMetrics().density);
        picker.setContentWidth(Math.max(width / 3, Math.min(width / 2, preferred)));
        picker.setOnDismissListener(() -> { reload = null; picker = null; });
        return picker;
    }

    private void showTabs() {
        ListPopupWindow popup = popup(count);
        if (web != null) {
            View add = getLayoutInflater().inflate(R.layout.new_tab, null);
            add.setOnClickListener(v -> { popup.dismiss(); newTab(null); });
            popup.setPromptPosition(ListPopupWindow.POSITION_PROMPT_ABOVE);
            popup.setPromptView(add);
        }
        popup.setAdapter(new BaseAdapter() {
            public int getCount() { return tabs.size(); }
            public WebView getItem(int position) { return tabs.get(position); }
            public long getItemId(int position) { return position; }
            public View getView(int position, View recycled, ViewGroup parent) {
                View row = recycled != null ? recycled : getLayoutInflater().inflate(R.layout.tab, parent, false);
                WebView page = getItem(position);
                String title = page.getTitle();
                if (title == null || title.isEmpty() || PageState.of(page).failed != null) title = address(page);
                if (title == null) title = getString(R.string.new_tab);
                ((TextView) row.findViewById(R.id.title)).setText(title);
                row.setBackgroundColor(getColor(page == web ? R.color.field : R.color.surface));
                row.setOnClickListener(v -> { popup.dismiss(); showTab(page); });
                View close = row.findViewById(R.id.close);
                close.setContentDescription(getString(R.string.close_named, title));
                close.setOnClickListener(v -> { popup.dismiss(); closeTab(page); });
                return row;
            }
        });
        popup.show();
    }

    private void closeTab(WebView page) {
        int index = tabs.indexOf(page);
        tabs.remove(index);
        if (page == web && tabs.isEmpty()) showHome();
        else if (page == web) showTab(tabs.get(Math.max(0, index - 1)));
        else updateCount();
        if (returnTab == page) returnTab = tabs.isEmpty() ? null : tabs.get(Math.max(0, index - 1));
        pages.removeView(page);
        page.destroy();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        String url = intent.getDataString();
        if (!URLUtil.isNetworkUrl(url)) return;
        leaveFullscreen();
        if (picker != null) picker.dismiss();
        if (!ready) pending.add(url);
        else if (!prefs.getBoolean("external", true) || (web == null && address.length() == 0)) open(url);
        else newTab(url);
    }

    @Override
    public void onBackPressed() {
        if (fullscreen != null) leaveFullscreen();
        else if (web == null) {
            if (returnTab == null) exitSession();
            else showTab(returnTab);
        } else if (address.hasFocus()) focusPage();
        else if (canGoBack()) goBack();
        else if (tabs.size() == 1) exitSession();
        else closeTab(web);
    }

    private void clearSessionData() {
        // Android exposes the shared HTTP cache through a WebView instance.
        if (tabs.isEmpty()) {
            WebView cleaner = new WebView(this);
            cleaner.clearCache(true);
            cleaner.destroy();
        } else tabs.get(0).clearCache(true);
        WebStorage.getInstance().deleteAllData();
    }

    void exitSession() {
        if (exiting) return;
        exiting = true;
        leaveFullscreen();
        for (WebView page : tabs) {
            page.stopLoading();
            page.onPause();
        }
        boolean clear = prefs.getBoolean("clear", true);
        if (clear) clearSessionData();
        destroyTabs();
        if (clear) CookieManager.getInstance().removeAllCookies(null);
        else CookieManager.getInstance().flush();
        finishAndRemoveTask();
    }

    private void destroyTabs() {
        if (picker != null) picker.dismiss();
        if (ask != null) ask.dismiss();
        for (WebView page : tabs) {
            pages.removeView(page);
            page.destroy();
        }
        tabs.clear();
        returnTab = null;
        draft = "";
        web = null;
    }

    private void leaveFullscreen() {
        if (fullscreen == null) return;
        WebChromeClient.CustomViewCallback callback = fullscreenCallback;
        View view = fullscreen;
        fullscreen = null;
        fullscreenCallback = null;
        if (view.getParent() instanceof ViewGroup) ((ViewGroup) view.getParent()).removeView(view);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().getDecorView().setSystemUiVisibility(previousUi);
        web.requestFocus();
        callback.onCustomViewHidden();
    }

    @Override
    protected void onDestroy() {
        leaveFullscreen();
        destroyTabs();
        super.onDestroy();
    }

    void open(String url) {
        if (web == null) {
            address.setText("");
            newTab(url);
            return;
        }
        loadPage(url);
    }

    private void loadPage(String url) {
        toolbar.setVisibility(View.VISIBLE);
        focusPage();
        displayUrl(url);
        PageState.of(web).request(url);
        web.loadUrl(url);
    }

    /** An address is opened, anything else is searched. Bare IPs and localhost get http: LAN devices rarely have https. */
    private String toUrl(String text) {
        if (text.matches("(?i)https?://\\S+")) return text;
        if (text.matches("(?i)(localhost|\\d{1,3}(\\.\\d{1,3}){3})(:\\d+)?([/?#]\\S*)?")) return "http://" + text;
        if (text.matches("[^\\s/?#@]+\\.[^\\s/?#@.]{2,}([/?#]\\S*)?")) return "https://" + text;
        return Options.search(prefs) + Uri.encode(text);
    }

    private void askDownload(String url, String agent, String disposition, String type, long size) {
        if (!URLUtil.isNetworkUrl(url)) {
            toast(R.string.failed);
            return;
        }
        if (isFinishing() || (ask != null && ask.isShowing())) return;
        String name = fileName(url, disposition, type);
        String detail = name + "\n" + Uri.parse(url).getHost()
                + (size > 0 ? "\n" + Formatter.formatFileSize(this, size) : "");
        ask = new AlertDialog.Builder(this).setTitle(R.string.ask).setMessage(detail)
                .setNegativeButton(R.string.no, null)
                .setPositiveButton(R.string.yes, (d, w) -> download(url, agent, name, type))
                .show();
    }

    /** Servers often send an APK as octet-stream, which guessFileName would rename to .bin. */
    private static String fileName(String url, String disposition, String type) {
        String plain = URLUtil.guessFileName(url, disposition, null);
        boolean generic = type == null || type.isEmpty() || type.equalsIgnoreCase("application/octet-stream");
        return generic || plain.toLowerCase().endsWith(".apk") ? plain : URLUtil.guessFileName(url, disposition, type);
    }

    private void download(String url, String agent, String name, String type) {
        try {
            String ext = name.substring(name.lastIndexOf('.') + 1).toLowerCase();
            String known = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
            DownloadManager.Request r = new DownloadManager.Request(Uri.parse(url));
            r.setTitle(name);
            r.setMimeType(ext.equals("apk") ? APK : known != null ? known : type);
            r.addRequestHeader("User-Agent", agent);
            String cookies = CookieManager.getInstance().getCookie(url);
            if (cookies != null) r.addRequestHeader("Cookie", cookies);
            r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            r.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
            getSystemService(DownloadManager.class).enqueue(r);
            toast(R.string.started);
        } catch (RuntimeException e) {
            toast(R.string.failed);
        }
    }

    private void toast(int text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }

    private class Pages extends WebViewClient {
        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            if (URLUtil.isNetworkUrl(request.getUrl().toString())) {
                // Redirects do not reach shouldInterceptRequest.
                if (request.isForMainFrame()) PageState.of(view).request(request.getUrl().toString());
                return false;
            }
            if (request.isForMainFrame()) toast(R.string.unsupported);
            return true;
        }

        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            if (request.isForMainFrame()) ((PageState) view.getTag()).request(request.getUrl().toString());
            return null;
        }

        /** WebView calls this once the server answers, or for its own error page. */
        @Override
        public void onPageStarted(WebView view, String url, Bitmap icon) {
            PageState.of(view).loaded(url);
            if (view == web) showError();
            if (view == web) toolbar.setVisibility(View.VISIBLE);
            if (view == web && !address.hasFocus()) displayUrl(url);
        }

        @Override
        public void doUpdateVisitedHistory(WebView view, String url, boolean reload) {
            PageState state = PageState.of(view);
            if (state.failed == null) state.current = url;
            if (view == web && !address.hasFocus()) displayUrl(url);
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            if (view == web && !address.hasFocus()) displayUrl(address(view));
        }

        @Override
        public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
            String description = String.valueOf(error.getDescription());
            if (!request.isForMainFrame() || description.contains("ERR_ABORTED")) return;
            PageState.of(view).network(request.getUrl().toString(), error.getErrorCode(), description);
            failed(view);
        }

        @Override
        public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
            handler.cancel();
            // WebView does not say whether this is the page itself or something inside it.
            PageState state = PageState.of(view);
            String host = Uri.parse(error.getUrl()).getHost();
            if (state.waiting && host != null && host.equalsIgnoreCase(Uri.parse(state.target).getHost())) {
                state.certificate(error.getUrl(), error.getPrimaryError());
                failed(view);
            } else toast(R.string.bad_certificate);
        }
    }
}
