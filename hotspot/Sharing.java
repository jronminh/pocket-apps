package local.shortcuts;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

/** Opens the Settings page with the hotspot and USB sharing switches. */
public class Sharing extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        try {
            startActivity(new Intent("android.settings.TETHER_SETTINGS")
                .setPackage("com.android.settings").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException e) {
            Toast.makeText(this, e.toString(), Toast.LENGTH_LONG).show();
        }
        finish();
    }
}
