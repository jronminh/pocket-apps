package local.browser;

import android.net.Uri;
import android.net.http.SslError;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BulletSpan;
import android.view.View;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.TextView;

/** Load state of one tab, kept as the tag of its WebView, and the error page drawn from it. */
final class PageState {
    // Written by shouldInterceptRequest on a background thread.
    volatile String target;
    volatile boolean waiting;
    /** Last page that really loaded. Null on a new tab and on WebView's own error page. */
    String current;
    String failed;
    private int title, hints;
    private String detail;
    /** WebView adds network errors to history. Blocked certificates and Stop leave it alone. */
    boolean inHistory;

    static PageState of(WebView page) { return (PageState) page.getTag(); }

    void request(String url) {
        target = url;
        waiting = true;
    }

    void loaded(String url) {
        waiting = false;
        current = url;
        failed = null;
    }

    /** The address to show: a pending load, then the failed page, then the page on screen. */
    String url(WebView page) {
        if (waiting) {
            String pending = page.getUrl();
            if (pending != null) return pending;
            return failed != null ? failed : target;
        }
        return failed != null ? failed : current != null ? current : page.getUrl();
    }

    /** True when an older page is still loaded underneath, so Back only needs to uncover it. */
    boolean covers() { return failed != null && !inHistory && current != null; }

    private void fail(String url, int title, int hints) {
        inHistory = false;
        waiting = false;
        failed = url;
        this.title = title;
        this.hints = hints;
        detail = "";
    }

    void stopped() { fail(target, R.string.error_stopped, R.string.error_stopped_hints); }

    void network(String url, int code, String description) {
        boolean committed = !waiting;
        if (description.contains("INTERNET_DISCONNECTED"))
            fail(url, R.string.error_offline, R.string.error_offline_hints);
        else if (code == WebViewClient.ERROR_HOST_LOOKUP)
            fail(url, R.string.error_host, R.string.error_host_hints);
        else if (code == WebViewClient.ERROR_TIMEOUT)
            fail(url, R.string.error_timeout, R.string.error_connect_hints);
        else if (description.contains("EMPTY_RESPONSE") || description.contains("CONNECTION_CLOSED")
                || description.contains("CONNECTION_RESET"))
            fail(url, R.string.error_interrupted, R.string.error_connect_hints);
        else if (code == WebViewClient.ERROR_CONNECT)
            fail(url, R.string.error_connect, R.string.error_connect_hints);
        else if (code == WebViewClient.ERROR_REDIRECT_LOOP)
            fail(url, R.string.error_redirect, R.string.error_redirect_hints);
        else if (code == WebViewClient.ERROR_FAILED_SSL_HANDSHAKE)
            fail(url, R.string.error_secure, R.string.error_handshake_hints);
        else {
            fail(url, R.string.error_generic, R.string.error_generic_hints);
            detail = description;
        }
        inHistory = committed;
        if (committed) current = null;
    }

    void certificate(String url, int error) {
        int reason = R.string.error_cert_invalid;
        if (error == SslError.SSL_EXPIRED || error == SslError.SSL_NOTYETVALID
                || error == SslError.SSL_DATE_INVALID) reason = R.string.error_cert_date;
        else if (error == SslError.SSL_IDMISMATCH) reason = R.string.error_cert_host;
        else if (error == SslError.SSL_UNTRUSTED) reason = R.string.error_cert_untrusted;
        fail(url, R.string.error_secure, reason);
    }

    void draw(View error) {
        String host = Uri.parse(failed).getHost();
        ((TextView) error.findViewById(R.id.error_title)).setText(title);
        SpannableStringBuilder text = new SpannableStringBuilder();
        float density = error.getResources().getDisplayMetrics().density;
        // One hint per line in the string resource.
        for (String line : error.getResources().getString(hints, host == null ? failed : host, detail).split("\n")) {
            if (text.length() > 0) text.append("\n");
            int start = text.length();
            text.append(line.trim());
            text.setSpan(new BulletSpan(Math.round(10 * density)), start, text.length(),
                    Spanned.SPAN_INCLUSIVE_EXCLUSIVE);
        }
        ((TextView) error.findViewById(R.id.error_hints)).setText(text);
        ((TextView) error.findViewById(R.id.error_url)).setText(failed);
    }

    // Resource ids are only valid within this process. That is enough for a live recreation.
    void save(Bundle out) {
        if (failed == null || inHistory) return;
        out.putString("failed", failed);
        out.putInt("title", title);
        out.putInt("hints", hints);
    }

    void restore(Bundle saved) {
        if (saved.containsKey("failed")) fail(saved.getString("failed"), saved.getInt("title"), saved.getInt("hints"));
    }
}
