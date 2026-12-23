package local.lanshare;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.os.Bundle;
import android.text.InputType;
import android.view.Menu;
import android.view.MenuItem;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Ready to receive. Other phones can find this one while it is open and a while after. */
public final class MainActivity extends Activity {
    private static final int KNOWN = 1, SETTINGS = 2, LOOK_AGAIN = 2000;
    private static final int[] STAY = {0, 5, 10, 30, 60};

    private final Runnable screen = this::refresh, look = this::look;
    private Hub hub;
    private TransferCard card;
    private TextView ready, status;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.main);
        hub = Hub.get(this);
        card = new TransferCard(this, hub.engine::dismiss);
        ready = findViewById(R.id.ready);
        status = findViewById(R.id.status);
    }

    @Override
    protected void onStart() {
        super.onStart();
        getSystemService(NotificationManager.class).cancel(TransferService.RESULT);
        // Broadcasts are not heard reliably with the screen off.
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        hub.show(screen, true);
        look();
    }

    @Override
    protected void onStop() {
        ready.removeCallbacks(look);
        hub.hide(screen);
        super.onStop();
    }

    /** Nothing reports a lost network, so look for one now and then. */
    private void look() {
        refresh();
        ready.postDelayed(look, LOOK_AGAIN);
    }

    private void refresh() {
        card.show(hub.engine.current());
        boolean offline = hub.links().isEmpty();
        ready.setText(offline || hub.cannotListen ? R.string.not_ready : R.string.ready);
        status.setText(hub.cannotListen ? getString(R.string.cannot_listen)
                : offline ? getString(R.string.no_network) : getString(R.string.ready_as, hub.name()));
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(0, KNOWN, 0, R.string.known);
        menu.add(0, SETTINGS, 1, R.string.settings);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == KNOWN) showKnown();
        else if (item.getItemId() == SETTINGS) showSettings();
        else return super.onOptionsItemSelected(item);
        return true;
    }

    /** Tap a known phone to forget it. */
    private void showKnown() {
        List<String> keys = new ArrayList<>(), names = new ArrayList<>();
        hub.known.all().forEach((key, name) -> {
            keys.add(key);
            names.add(getString(R.string.known_row, name, key.substring(0, 8)));
        });
        AlertDialog.Builder dialog = new AlertDialog.Builder(this).setNegativeButton(R.string.close, null);
        if (keys.isEmpty()) {
            dialog.setTitle(R.string.known).setMessage(R.string.none_known).show();
            return;
        }
        dialog.setTitle(R.string.known_help).setItems(names.toArray(new String[0]), (d, which) ->
                new AlertDialog.Builder(this).setMessage(getString(R.string.forget_question, names.get(which)))
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(R.string.forget, (d2, w) -> hub.known.forget(keys.get(which)))
                        .show()).show();
    }

    private void showSettings() {
        String[] rows = {getString(R.string.setting_row, getString(R.string.name), hub.name()),
                getString(R.string.setting_row, getString(R.string.stay), stay(hub.stay()))};
        new AlertDialog.Builder(this).setTitle(R.string.settings).setNegativeButton(R.string.close, null)
                .setItems(rows, (d, which) -> {
                    if (which == 0) askName();
                    else askStay();
                }).show();
    }

    private String stay(int minutes) {
        return minutes == 0 ? getString(R.string.stay_none)
                : getString(R.string.minutes, minutes);
    }

    private void askStay() {
        String[] choices = new String[STAY.length];
        int now = -1;
        for (int i = 0; i < STAY.length; i++) {
            choices[i] = stay(STAY[i]);
            if (STAY[i] == hub.stay()) now = i;
        }
        new AlertDialog.Builder(this).setTitle(R.string.stay).setSingleChoiceItems(choices, now, (d, which) -> {
            hub.setStay(STAY[which]);
            d.dismiss();
        }).setNegativeButton(android.R.string.cancel, null).show();
    }

    private void askName() {
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setText(hub.name());
        FrameLayout frame = new FrameLayout(this);
        int side = (int) (20 * getResources().getDisplayMetrics().density);
        frame.setPadding(side, 0, side, 0);
        frame.addView(input);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(R.string.name).setView(frame)
                .setPositiveButton(android.R.string.ok, (d, which) -> hub.rename(input.getText().toString()))
                .setNegativeButton(android.R.string.cancel, null).create();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        dialog.show();
        input.requestFocus();
    }
}
