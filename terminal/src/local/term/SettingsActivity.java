package local.term;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.InputType;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

public final class SettingsActivity extends Activity {
    static final String STARTUP = "startup";
    static final String INITIAL = "initial";
    static final String TERM = "term";
    static final String HOME = "home";
    static final String SOURCE_MKSHRC = "source_mkshrc";
    static final String CLOSE_ON_EXIT = "close_on_exit";
    static final String TEXT_SIZE = "text_size";
    static final String KEEP_SCREEN_ON = "keep_screen_on";
    static final String KEEP_CPU_AWAKE = "keep_cpu_awake";

    static final String DEFAULT_STARTUP = "sh";
    static final String DEFAULT_TERM = "xterm-256color";
    static final int DEFAULT_SIZE = 14;
    static final int MIN_SIZE = 8;
    static final int MAX_SIZE = 36;

    static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("terminal", MODE_PRIVATE);
    }

    private LinearLayout form;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        SharedPreferences prefs = preferences(this);
        ScrollView scroll = new ScrollView(this);
        form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(16 * getResources().getDisplayMetrics().density);
        form.setPadding(padding, padding, padding, padding);
        form.setFocusableInTouchMode(true);
        scroll.addView(form);

        Switch screen = option(R.string.keep_screen_on, prefs.getBoolean(KEEP_SCREEN_ON, false));
        TextView note = new TextView(this);
        note.setText(R.string.next_session);
        note.setPadding(0, padding, 0, padding);
        form.addView(note);

        int commandInput = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD;
        EditText startup = field(R.string.startup_command, prefs.getString(STARTUP, DEFAULT_STARTUP), commandInput);
        EditText initial = field(R.string.initial_command, prefs.getString(INITIAL, ""), commandInput);
        EditText term = field(R.string.term_variable, prefs.getString(TERM, DEFAULT_TERM), commandInput);
        EditText home = field(R.string.home_variable, prefs.getString(HOME, ""), commandInput);
        home.setHint(getDir("home", MODE_PRIVATE).getAbsolutePath());
        Switch source = option(R.string.source_mkshrc, prefs.getBoolean(SOURCE_MKSHRC, true));
        Switch close = option(R.string.close_on_exit, prefs.getBoolean(CLOSE_ON_EXIT, true));
        Switch cpu = option(R.string.keep_cpu_awake, prefs.getBoolean(KEEP_CPU_AWAKE, false));
        EditText size = field(R.string.text_size, Integer.toString(prefs.getInt(TEXT_SIZE, DEFAULT_SIZE)),
                InputType.TYPE_CLASS_NUMBER);

        Button save = new Button(this);
        save.setText(R.string.save);
        save.setOnClickListener(v -> {
            int textSize = 0;
            try {
                textSize = Integer.parseInt(size.getText().toString().trim());
            } catch (NumberFormatException ignored) {
                // Leave the value outside the allowed range.
            }
            if (textSize < MIN_SIZE || textSize > MAX_SIZE) {
                size.setError(getString(R.string.text_size_error, MIN_SIZE, MAX_SIZE));
                size.requestFocus();
                return;
            }
            prefs.edit()
                    .putString(STARTUP, startup.getText().toString())
                    .putString(INITIAL, initial.getText().toString())
                    .putString(TERM, term.getText().toString().trim())
                    .putString(HOME, home.getText().toString().trim())
                    .putBoolean(SOURCE_MKSHRC, source.isChecked())
                    .putBoolean(CLOSE_ON_EXIT, close.isChecked())
                    .putBoolean(KEEP_SCREEN_ON, screen.isChecked())
                    .putBoolean(KEEP_CPU_AWAKE, cpu.isChecked())
                    .putInt(TEXT_SIZE, textSize)
                    .apply();
            finish();
        });
        form.addView(save);
        setContentView(scroll);
        form.requestFocus();
    }

    private EditText field(int labelId, String value, int inputType) {
        EditText input = new EditText(this);
        // The label IDs also let Android restore unsaved field values after recreation.
        input.setId(labelId);
        input.setInputType(inputType);
        input.setSingleLine(true);
        input.setText(value);
        TextView label = new TextView(this);
        label.setText(labelId);
        label.setLabelFor(input.getId());
        form.addView(label);
        form.addView(input);
        return input;
    }

    private Switch option(int labelId, boolean checked) {
        Switch toggle = new Switch(this);
        toggle.setId(labelId);
        toggle.setText(labelId);
        toggle.setChecked(checked);
        toggle.setMinHeight(Math.round(48 * getResources().getDisplayMetrics().density));
        form.addView(toggle);
        return toggle;
    }
}
