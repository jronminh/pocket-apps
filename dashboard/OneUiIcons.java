package local.dashboard;

import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.graphics.Color;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.InsetDrawable;

/** Resolve the installed skin by name. Private resource IDs can change between builds. */
final class OneUiIcons {
    private static final String HOME = "com.sec.android.app.launcher";
    private static final String SETTINGS = "com.android.settings";

    private static Drawable lookup(Context context, String pkg, String name) {
        try {
            Resources res = context.getPackageManager().getResourcesForApplication(pkg);
            int id = res.getIdentifier(name, "drawable", pkg);
            return id == 0 ? null : res.getDrawable(id, null).mutate();
        } catch (PackageManager.NameNotFoundException | Resources.NotFoundException | SecurityException e) {
            return null;
        }
    }

    static Drawable allApps(Context context) {
        Drawable icon = lookup(context, HOME, "ic_allapps");
        return icon != null ? icon : context.getDrawable(R.drawable.apps);
    }

    static Drawable noApp(Context context) {
        Drawable icon = lookup(context, HOME, "quick_option_ic_remove");
        if (icon == null) return context.getDrawable(R.drawable.no_app);
        icon.setTint(context.getColor(R.color.text_dim));
        return new InsetDrawable(icon, 0.12f);
    }

    static Drawable app(Context context, String pkg, Drawable original) {
        if ("local.browser".equals(pkg)) {
            Drawable icon = lookup(context, SETTINGS, "sec_notification_badge_preview_icon_internet");
            if (icon != null) return icon;
        } else if ("local.shortcuts".equals(pkg)) {
            Drawable icon = lookup(context, SETTINGS, "ic_hotspot");
            if (icon != null) {
                icon.setTint(Color.WHITE);
                return new AdaptiveIconDrawable(new ColorDrawable(0xff15803d), new InsetDrawable(icon, 0.24f));
            }
        }
        return original;
    }
}
