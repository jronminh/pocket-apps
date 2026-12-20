package local.browser;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.util.Base64;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.webkit.WebView;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Locale;

/** One local shortcut grid shared by all blank tabs. No page or icon requests. */
final class Home {
    private static final int LIMIT = 8;
    private final Browser browser;
    private final SharedPreferences store;
    private final ArrayList<Pin> pins = new ArrayList<>();
    private final ScrollView root;
    private final LinearLayout rows;

    private static final class Pin {
        final String name, url, icon;

        Pin(String name, String url, String icon) {
            this.name = name;
            this.url = url;
            this.icon = icon;
        }
    }

    Home(Browser browser) {
        this.browser = browser;
        store = browser.getSharedPreferences("homepage", Context.MODE_PRIVATE);
        for (int i = 0; i < store.getInt("count", 0); i++) {
            pins.add(new Pin(store.getString("name" + i, ""), store.getString("url" + i, ""),
                    store.getString("icon" + i, null)));
        }
        root = new ScrollView(browser);
        rows = new LinearLayout(browser);
        rows.setOrientation(LinearLayout.VERTICAL);
        int inset = Math.round(12 * browser.getResources().getDisplayMetrics().density);
        rows.setPadding(inset, 2 * inset, inset, inset);
        root.addView(rows);
        draw();
    }

    View view() { return root; }

    private void save() {
        SharedPreferences.Editor editor = store.edit().clear().putInt("count", pins.size());
        for (int i = 0; i < pins.size(); i++) {
            Pin pin = pins.get(i);
            editor.putString("name" + i, pin.name).putString("url" + i, pin.url)
                    .putString("icon" + i, pin.icon);
        }
        editor.apply();
        draw();
    }

    private void draw() {
        rows.removeAllViews();
        for (int first = 0; first <= pins.size() && first < LIMIT; first += 4) {
            LinearLayout row = new LinearLayout(browser);
            rows.addView(row);
            for (int i = first; i < first + 4; i++) {
                View tile = browser.getLayoutInflater().inflate(R.layout.home_tile, row, false);
                row.addView(tile);
                TextView label = tile.findViewById(R.id.home_label);
                TextView letter = tile.findViewById(R.id.home_letter);
                if (i > pins.size()) {
                    tile.setVisibility(View.INVISIBLE);
                } else if (i == pins.size()) {
                    label.setText(R.string.home_add);
                    letter.setText("+");
                    letter.setTextSize(26);
                    tile.setOnClickListener(v -> edit(null, "", "", null));
                } else {
                    Pin pin = pins.get(i);
                    label.setText(pin.name);
                    if (pin.icon != null) {
                        byte[] png = Base64.decode(pin.icon, Base64.NO_WRAP);
                        ImageView image = tile.findViewById(R.id.home_icon);
                        image.setImageBitmap(BitmapFactory.decodeByteArray(png, 0, png.length));
                    } else {
                        letter.setText(pin.name.substring(0, pin.name.offsetByCodePoints(0, 1))
                                .toUpperCase(Locale.ROOT));
                    }
                    tile.setOnClickListener(v -> browser.open(pin.url));
                    tile.setOnLongClickListener(v -> { options(v, pin); return true; });
                }
            }
        }
    }

    private void options(View tile, Pin pin) {
        browser.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(tile.getWindowToken(), 0);
        PopupMenu menu = new PopupMenu(browser, tile);
        int i = pins.indexOf(pin);
        menu.getMenu().add(0, R.string.open_tab, 0, R.string.open_tab);
        menu.getMenu().add(0, R.string.home_edit, 0, R.string.home_edit);
        if (i > 0) menu.getMenu().add(0, R.string.home_earlier, 0, R.string.home_earlier);
        if (i + 1 < pins.size()) menu.getMenu().add(0, R.string.home_later, 0, R.string.home_later);
        menu.getMenu().add(0, R.string.home_remove, 0, R.string.home_remove);
        menu.setOnMenuItemClickListener(item -> {
            int action = item.getItemId();
            if (action == R.string.open_tab) browser.newTab(pin.url);
            else if (action == R.string.home_edit) edit(pin, pin.name, pin.url, pin.icon);
            else {
                if (action == R.string.home_remove) pins.remove(i);
                else Collections.swap(pins, i, action == R.string.home_earlier ? i - 1 : i + 1);
                save();
            }
            return true;
        });
        menu.show();
    }

    void pin(WebView page) {
        String url = page.getUrl();
        for (Pin p : pins) {
            if (p.url.equals(url)) {
                edit(p, p.name, p.url, p.icon);
                return;
            }
        }
        if (pins.size() == LIMIT) {
            Toast.makeText(browser, R.string.home_full, Toast.LENGTH_LONG).show();
            return;
        }
        Bitmap icon = page.getFavicon();
        String encoded = null;
        if (icon != null) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            Bitmap.createScaledBitmap(icon, 64, 64, true).compress(Bitmap.CompressFormat.PNG, 100, bytes);
            encoded = Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP);
        }
        edit(null, page.getTitle(), url, encoded);
    }

    private void edit(Pin original, String name, String url, String icon) {
        View fields = browser.getLayoutInflater().inflate(R.layout.home_edit, null);
        EditText title = fields.findViewById(R.id.home_name);
        EditText address = fields.findViewById(R.id.home_url);
        title.setText(name);
        address.setText(url);
        AlertDialog dialog = new AlertDialog.Builder(browser)
                .setTitle(original == null ? R.string.pin_home : R.string.home_edit)
                .setView(fields)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(original == null ? R.string.home_pin : R.string.home_save, null)
                .show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String target = normalize(address.getText().toString());
            if (target == null) {
                address.requestFocus();
                address.setError(browser.getString(R.string.home_invalid));
                return;
            }
            for (Pin p : pins) {
                if (p != original && p.url.equals(target)) {
                    address.requestFocus();
                    address.setError(browser.getString(R.string.home_duplicate));
                    return;
                }
            }
            String label = title.getText().toString().trim();
            if (label.isEmpty()) label = Uri.parse(target).getHost();
            Pin changed = new Pin(label, target, target.equals(url) ? icon : null);
            if (original == null) pins.add(changed);
            else pins.set(pins.indexOf(original), changed);
            save();
            dialog.dismiss();
            Toast.makeText(browser, R.string.home_saved, Toast.LENGTH_SHORT).show();
        });
    }

    private static String normalize(String input) {
        String url = input.trim();
        if (!url.contains("://")) {
            boolean local = url.matches("(?i)(localhost|\\d{1,3}(\\.\\d{1,3}){3})(:\\d+)?([/?#].*)?");
            url = (local ? "http://" : "https://") + url;
        }
        try {
            URI uri = URI.create(url);
            if (!"http".equalsIgnoreCase(uri.getScheme()) && !"https".equalsIgnoreCase(uri.getScheme()))
                return null;
            if (uri.getHost() == null || uri.getUserInfo() != null || uri.getPort() > 65535) return null;
            return url;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }
}
