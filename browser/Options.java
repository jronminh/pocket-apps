package local.browser;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;

final class Options {
    private static final String[] SEARCH = {
        "https://duckduckgo.com/?q=", "https://www.google.com/search?q=", "https://www.bing.com/search?q="
    };

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("options", Context.MODE_PRIVATE);
    }

    // v5 had no preferences. On first run, preserve its clearing policy on
    // upgrades. If the installation history is unknown, err towards privacy.
    static void initialize(Context context) {
        SharedPreferences prefs = prefs(context);
        if (prefs.contains("clear")) return;
        boolean clear = true;
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            clear = info.firstInstallTime <= 0 || info.firstInstallTime != info.lastUpdateTime;
        } catch (PackageManager.NameNotFoundException ignored) {}
        prefs.edit().putBoolean("clear", clear).apply();
    }

    static Context themed(Context base) {
        int theme = prefs(base).getInt("theme", 0);
        if (theme == 0) return base;
        Configuration override = new Configuration();
        override.uiMode = theme == 1 ? Configuration.UI_MODE_NIGHT_NO : Configuration.UI_MODE_NIGHT_YES;
        return base.createConfigurationContext(override);
    }

    static String search(SharedPreferences prefs) {
        return SEARCH[prefs.getInt("search", 0)];
    }
}
