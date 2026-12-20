package local.browser;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Bundle;
import android.os.Environment;
import android.text.format.Formatter;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.MimeTypeMap;
import android.webkit.SslErrorHandler;
import android.webkit.URLUtil;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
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

/** One in-memory browsing session. Only downloads survive an explicit exit. */
public class Browser extends Activity {
    private static final String SEARCH = "https://duckduckgo.com/?q=";
    private static final String APK = "application/vnd.android.package-archive";

    private final ArrayList<WebView> tabs = new ArrayList<>();
    private FrameLayout pages;
    private TextView count;
    private ImageButton reload;
    private ListPopupWindow picker;
    private WebView web;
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
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.main);
        pages = findViewById(R.id.pages);
        count = findViewById(R.id.tabs);
        reload = findViewById(R.id.reload);
        address = findViewById(R.id.address);
        progress = findViewById(R.id.progress);

        address.setOnEditorActionListener((v, action, event) -> {
            String text = address.getText().toString().trim();
            if (!text.isEmpty()) open(toUrl(text));
            return true;
        });
        address.setOnFocusChangeListener((v, focused) -> {
            if (web == null) return;
            displayUrl(web.getUrl());
            if (focused) address.selectAll();
        });
        reload.setOnClickListener(v -> {
            if (web.getProgress() < 100) {
                web.stopLoading();
                loading(100);
            } else web.reload();
        });
        count.setOnClickListener(v -> showTabs());
        count.setOnLongClickListener(v -> { newTab(null); return true; });
        findViewById(R.id.menu).setOnClickListener(v -> Actions.show(this, v, web));

        // Never restore URLs from a dead process. Queue incoming links until cleanup completes.
        String initial = state == null ? getIntent().getDataString() : null;
        if (URLUtil.isNetworkUrl(initial)) pending.add(initial);
        web = createPage();
        tabs.add(web);
        pages.addView(web);
        showTab(web);
        address.setEnabled(false);
        count.setEnabled(false);
        findViewById(R.id.menu).setEnabled(false);
        clearSessionData();
        CookieManager.getInstance().removeAllCookies(done -> {
            if (isDestroyed() || exiting) return;
            ready = true;
            address.setEnabled(true);
            count.setEnabled(true);
            findViewById(R.id.menu).setEnabled(true);
            if (pending.isEmpty()) focusAddress();
            else {
                open(pending.get(0));
                for (int i = 1; i < pending.size(); i++) newTab(pending.get(i));
                pending.clear();
            }
        });
    }

    private WebView createPage() {
        WebView page = new WebView(this);
        page.setVisibility(View.INVISIBLE);
        page.setOnLongClickListener(v -> Actions.longPress(this, page));
        WebSettings s = page.getSettings();
        s.setJavaScriptEnabled(true);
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
        reload.setImageResource(busy ? R.drawable.stop : R.drawable.reload);
        reload.setContentDescription(getString(busy ? R.string.stop : R.string.reload));
        reload.setVisibility(busy || web.getUrl() != null ? View.VISIBLE : View.GONE);
    }

    private void displayUrl(String url) {
        boolean compact = !address.hasFocus() && URLUtil.isNetworkUrl(url);
        Uri uri = compact ? Uri.parse(url) : null;
        String host = compact ? uri.getHost() : null;
        int icon = 0;
        if (host != null) {
            if (uri.getPort() >= 0) host += ":" + uri.getPort();
            icon = URLUtil.isHttpsUrl(url) && url.equals(web.getUrl()) && web.getCertificate() != null
                    ? R.drawable.lock : R.drawable.info;
        }
        address.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0);
        address.setText(host != null ? host : url);
    }

    void newTab(String url) {
        if (!ready || exiting) return;
        WebView page = createPage();
        tabs.add(page);
        pages.addView(page);
        showTab(page);
        if (url != null) open(url);
        else focusAddress();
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
            // onPause alone can leave HTML audio playing in a hidden tab.
            web.evaluateJavascript("document.querySelectorAll('audio,video').forEach(m=>m.pause())", null);
            web.onPause();
            web.setVisibility(View.GONE);
            web = page;
            web.onResume();
        }
        web.setVisibility(web.getUrl() == null ? View.INVISIBLE : View.VISIBLE);
        updateCount();
        if (web.getUrl() == null) address.requestFocus();
        else focusPage();
        displayUrl(web.getUrl());
        loading(web.getUrl() == null ? 100 : web.getProgress());
    }

    private void updateCount() {
        count.setText(Integer.toString(tabs.size()));
        count.setContentDescription(getString(R.string.tabs, tabs.size()));
    }

    private void focusPage() {
        web.requestFocus();
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(web.getWindowToken(), 0);
    }

    private void showTabs() {
        picker = new ListPopupWindow(this);
        picker.setAnchorView(count);
        picker.setModal(true);
        picker.setInputMethodMode(ListPopupWindow.INPUT_METHOD_NOT_NEEDED);
        picker.setContentWidth(Math.min(pages.getWidth() * 4 / 5,
                Math.round(300 * getResources().getDisplayMetrics().density)));
        picker.setAdapter(new BaseAdapter() {
            public int getCount() { return tabs.size(); }
            public WebView getItem(int position) { return tabs.get(position); }
            public long getItemId(int position) { return position; }
            public View getView(int position, View recycled, ViewGroup parent) {
                View row = recycled != null ? recycled : getLayoutInflater().inflate(R.layout.tab, parent, false);
                WebView page = getItem(position);
                String title = page.getTitle();
                if (title == null || title.isEmpty()) title = page.getUrl();
                if (title == null) title = getString(R.string.new_tab);
                ((TextView) row.findViewById(R.id.title)).setText(title);
                row.setBackgroundColor(getColor(page == web ? R.color.field : R.color.surface));
                row.setOnClickListener(v -> { picker.dismiss(); showTab(page); });
                View close = row.findViewById(R.id.close);
                close.setContentDescription(getString(R.string.close_named, title));
                close.setOnClickListener(v -> { picker.dismiss(); closeTab(page); });
                return row;
            }
        });
        picker.show();
    }

    private void closeTab(WebView page) {
        if (tabs.size() == 1) { exitSession(); return; }
        int index = tabs.indexOf(page);
        tabs.remove(index);
        if (page == web) showTab(tabs.get(Math.max(0, index - 1)));
        else updateCount();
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
        else if (web.getUrl() == null && address.length() == 0) open(url);
        else newTab(url);
    }

    @Override
    public void onBackPressed() {
        if (fullscreen != null) leaveFullscreen();
        else if (address.hasFocus() && web.getUrl() != null) focusPage();
        else if (web.canGoBack()) web.goBack();
        else closeTab(web);
    }

    private void clearSessionData() {
        web.clearCache(true);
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
        clearSessionData();
        destroyTabs();
        CookieManager.getInstance().removeAllCookies(null);
        finishAndRemoveTask();
    }

    private void destroyTabs() {
        if (picker != null) picker.dismiss();
        if (ask != null) ask.dismiss();
        pages.removeAllViews();
        for (WebView page : tabs) page.destroy();
        tabs.clear();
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
        if (web != null) destroyTabs();
        super.onDestroy();
    }

    private void open(String url) {
        web.setVisibility(View.VISIBLE);
        focusPage();
        displayUrl(url);
        web.loadUrl(url);
    }

    /** An address is opened, anything else is searched. Bare IPs and localhost get http: LAN devices rarely have https. */
    private static String toUrl(String text) {
        if (text.matches("(?i)https?://\\S+")) return text;
        if (text.matches("(?i)(localhost|\\d{1,3}(\\.\\d{1,3}){3})(:\\d+)?([/?#]\\S*)?")) return "http://" + text;
        if (text.matches("[^\\s/?#@]+\\.[^\\s/?#@.]{2,}([/?#]\\S*)?")) return "https://" + text;
        return SEARCH + Uri.encode(text);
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
            if (URLUtil.isNetworkUrl(request.getUrl().toString())) return false;
            if (request.isForMainFrame()) toast(R.string.unsupported);
            return true;
        }

        @Override
        public void onPageStarted(WebView view, String url, Bitmap icon) {
            if (view == web && !address.hasFocus()) displayUrl(url);
        }

        @Override
        public void doUpdateVisitedHistory(WebView view, String url, boolean reload) {
            if (view == web && !address.hasFocus()) displayUrl(url);
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            if (view == web && !address.hasFocus()) displayUrl(view.getUrl());
        }

        @Override
        public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
            handler.cancel();
            toast(R.string.bad_certificate);
        }
    }
}
