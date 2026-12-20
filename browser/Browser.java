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
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.Toast;

/** One page, one address field, downloads to the public Download folder. Keeps nothing between launches. */
public class Browser extends Activity {
    private static final String SEARCH = "https://duckduckgo.com/?q=";
    private static final String APK = "application/vnd.android.package-archive";

    private WebView web;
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
        web = findViewById(R.id.web);
        address = findViewById(R.id.address);
        progress = findViewById(R.id.progress);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        web.setWebViewClient(new Pages());
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onShowCustomView(View view, CustomViewCallback callback) {
                if (fullscreen != null || isFinishing() || isDestroyed()) {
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
                leaveFullscreen();
            }

            @Override
            public void onProgressChanged(WebView view, int percent) {
                progress.setProgress(percent);
                progress.setVisibility(percent < 100 ? View.VISIBLE : View.INVISIBLE);
            }
        });
        web.setDownloadListener((url, agent, disposition, type, size) ->
                askDownload(url, agent, disposition, type, size));

        address.setOnEditorActionListener((v, action, event) -> {
            String text = address.getText().toString().trim();
            if (!text.isEmpty()) open(toUrl(text));
            return true;
        });
        address.setOnFocusChangeListener((v, focused) -> {
            if (!focused && web.getUrl() != null) address.setText(web.getUrl());
        });
        findViewById(R.id.reload).setOnClickListener(v -> web.reload());

        if (state != null && web.restoreState(state) != null) {
            web.setVisibility(View.VISIBLE);
            return;
        }
        // A fresh launch: drop what the last one left, and only then load anything.
        web.clearCache(true);
        WebStorage.getInstance().deleteAllData();
        CookieManager.getInstance().removeAllCookies(done -> openIntent(getIntent()));
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (URLUtil.isNetworkUrl(intent.getDataString())) leaveFullscreen();
        openIntent(intent);
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        web.saveState(state);
    }

    @Override
    public void onBackPressed() {
        if (fullscreen != null) leaveFullscreen();
        else if (web.canGoBack()) web.goBack();
        else finishAndRemoveTask();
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
        if (ask != null) ask.dismiss();
        web.destroy();
        super.onDestroy();
    }

    private void openIntent(Intent intent) {
        if (isDestroyed()) return;
        String url = intent.getDataString();
        if (url != null && URLUtil.isNetworkUrl(url)) open(url);
        else if (web.getUrl() == null) address.requestFocus();
    }

    private void open(String url) {
        web.setVisibility(View.VISIBLE);
        web.requestFocus();
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(web.getWindowToken(), 0);
        address.setText(url);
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
            if (!address.hasFocus()) address.setText(url);
        }

        @Override
        public void doUpdateVisitedHistory(WebView view, String url, boolean reload) {
            if (!address.hasFocus()) address.setText(url);
        }

        @Override
        public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
            handler.cancel();
            toast(R.string.bad_certificate);
        }
    }
}
