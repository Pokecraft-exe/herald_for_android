package codes.herald.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Iterator;

/**
 * Paramètres d'un projet (format de herald.config.json) : fichiers ignorés,
 * règles désactivées et seuils. Sans fichier dans le projet, ils sont gardés
 * dans l'app ; avec, le fichier fait foi et il est réécrit.
 */
public final class SettingsActivity extends Activity {
    private static final String EXTRA_PATH = "path";
    private static final String[][] THRESHOLDS = {
        {"maxFileLines", "500"}, {"maxLineLength", "0"}, {"maxFunctionLines", "0"},
        {"maxParams", "0"}, {"maxComplexity", "0"}, {"maxNesting", "0"}, {"maxMethods", "0"},
    };

    private String path;
    private String source;
    private JSONObject config = new JSONObject();
    private boolean raw;
    private boolean dirty;
    private ScrollView scroll;
    private EditText rawEditor;

    static void open(Context c, String path) {
        c.startActivity(new Intent(c, SettingsActivity.class).putExtra(EXTRA_PATH, path));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        path = getIntent().getStringExtra(EXTRA_PATH);
        if (getActionBar() != null) getActionBar().setDisplayHomeAsUpEnabled(true);
        setTitle(R.string.settings_title);
        scroll = new ScrollView(this);
        setContentView(scroll);
        Bg.run(this, () -> Herald.projectSettings(path), s -> {
            source = s.optString("source");
            String text = s.optString("text", "");
            try {
                config = text.trim().isEmpty() ? new JSONObject() : new JSONObject(text);
            } catch (JSONException e) {
                // Fichier illisible : on passe en mode texte pour le corriger.
                raw = true;
                rawText = text;
            }
            render();
        }, e -> Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show());
    }

    private String rawText;

    private void render() {
        invalidateOptionsMenu();
        LinearLayout col = V.column(this);
        int p = V.dp(this, V.isTablet(this) ? 24 : 16);
        col.setPadding(p, p / 2, p, p * 2);

        LinearLayout info = V.card(this);
        info.addView(V.body(this, getString("file".equals(source) ? R.string.settings_source_file
                : R.string.settings_source_local)));
        col.addView(info);

        if (raw) {
            rawEditor = new EditText(this);
            rawEditor.setTypeface(Typeface.MONOSPACE);
            rawEditor.setTextSize(13);
            rawEditor.setGravity(Gravity.TOP | Gravity.START);
            rawEditor.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            rawEditor.setMinLines(14);
            rawEditor.setBackgroundResource(R.drawable.code_block);
            rawEditor.setPadding(p, p, p, p);
            rawEditor.setText(rawText != null ? rawText : pretty());
            col.addView(rawEditor, V.matchWidth());
        } else {
            col.addView(V.section(this, getString(R.string.settings_ignore)));
            col.addView(V.text(this, getString(R.string.settings_ignore_help), 13, R.color.ink_soft));
            col.addView(listCard(array("ignore"), "ignore", R.string.settings_ignore_add, R.string.settings_ignore_hint));

            col.addView(V.section(this, getString(R.string.settings_disabled)));
            col.addView(listCard(rulesDisable(), "rules.disable", R.string.settings_disabled_add,
                    R.string.settings_disabled_hint));

            col.addView(V.section(this, getString(R.string.settings_thresholds)));
            col.addView(V.text(this, getString(R.string.settings_thresholds_help), 13, R.color.ink_soft));
            LinearLayout card = V.card(this);
            JSONObject th = config.optJSONObject("thresholds");
            String[] labels = getResources().getStringArray(R.array.threshold_labels);
            for (int i = 0; i < THRESHOLDS.length; i++) {
                String key = THRESHOLDS[i][0];
                LinearLayout row = V.row(this);
                row.addView(V.text(this, labels[i], 14, R.color.ink), V.weight(1));
                EditText field = new EditText(this);
                field.setInputType(InputType.TYPE_CLASS_NUMBER);
                field.setEms(4);
                field.setGravity(Gravity.END);
                field.setHint(THRESHOLDS[i][1]);
                if (th != null && th.has(key)) field.setText(String.valueOf(th.optInt(key)));
                field.addTextChangedListener(new android.text.TextWatcher() {
                    @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
                    @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
                    @Override public void afterTextChanged(android.text.Editable s) {
                        setThreshold(key, s.toString().trim());
                    }
                });
                row.addView(field);
                card.addView(row);
            }
            col.addView(card);
        }
        scroll.removeAllViews();
        scroll.addView(V.isTablet(this) ? V.centered(this, col, 900) : col);
    }

    private JSONArray array(String key) {
        JSONArray a = config.optJSONArray(key);
        if (a == null) {
            a = new JSONArray();
            put(config, key, a);
        }
        return a;
    }

    private JSONArray rulesDisable() {
        JSONObject rules = config.optJSONObject("rules");
        if (rules == null) {
            rules = new JSONObject();
            put(config, "rules", rules);
        }
        JSONArray a = rules.optJSONArray("disable");
        if (a == null) {
            a = new JSONArray();
            put(rules, "disable", a);
        }
        return a;
    }

    private static void put(JSONObject o, String k, Object v) {
        try {
            o.put(k, v);
        } catch (JSONException ignored) {
            // clé non nulle : n'arrive pas
        }
    }

    private void setThreshold(String key, String value) {
        JSONObject th = config.optJSONObject("thresholds");
        if (th == null) {
            th = new JSONObject();
            put(config, "thresholds", th);
        }
        if (value.isEmpty()) th.remove(key);
        else {
            try {
                put(th, key, Integer.parseInt(value));
            } catch (NumberFormatException ignored) {
                return;
            }
        }
        if (th.length() == 0) config.remove("thresholds");
        dirty = true;
    }

    /** Liste de pastilles retirables, avec « + Ajouter ». */
    private View listCard(JSONArray values, String what, int addLabel, int hint) {
        LinearLayout card = V.card(this);
        if (values.length() == 0) {
            card.addView(V.text(this, getString(R.string.settings_none), 14, R.color.ink_soft));
        }
        for (int i = 0; i < values.length(); i++) {
            final int index = i;
            LinearLayout row = V.row(this);
            row.setPadding(0, V.dp(this, 4), 0, V.dp(this, 4));
            row.addView(V.mono(this, values.optString(i), 14), V.weight(1));
            TextView remove = V.text(this, "✕", 16, R.color.ink_soft);
            remove.setPadding(V.dp(this, 12), V.dp(this, 4), V.dp(this, 4), V.dp(this, 4));
            V.clickable(remove);
            remove.setOnClickListener(v -> {
                values.remove(index);
                dirty = true;
                render();
            });
            row.addView(remove);
            card.addView(row);
        }
        TextView add = V.text(this, "+  " + getString(addLabel), 14, R.color.accent_text);
        add.setPadding(0, V.dp(this, 10), 0, 0);
        V.clickable(add);
        add.setOnClickListener(v -> {
            EditText input = new EditText(this);
            input.setSingleLine(true);
            input.setHint(hint);
            input.setTypeface(Typeface.MONOSPACE);
            LinearLayout box = V.column(this);
            int p = V.dp(this, 20);
            box.setPadding(p, 0, p, 0);
            box.addView(input, V.matchWidth());
            new AlertDialog.Builder(this)
                    .setTitle(addLabel)
                    .setView(box)
                    .setPositiveButton(R.string.add, (d, w) -> {
                        String value = input.getText().toString().trim();
                        if (value.isEmpty()) return;
                        for (int i = 0; i < values.length(); i++) if (value.equals(values.optString(i))) return;
                        values.put(value);
                        dirty = true;
                        render();
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        });
        card.addView(add);
        return card;
    }

    /** JSON à écrire : sans les listes vides. */
    private String pretty() {
        try {
            JSONObject out = new JSONObject(config.toString());
            JSONArray ignore = out.optJSONArray("ignore");
            if (ignore != null && ignore.length() == 0) out.remove("ignore");
            JSONObject rules = out.optJSONObject("rules");
            if (rules != null) {
                JSONArray disable = rules.optJSONArray("disable");
                if (disable != null && disable.length() == 0) rules.remove("disable");
                if (rules.length() == 0) out.remove("rules");
            }
            Iterator<String> keys = out.keys();
            return keys.hasNext() ? out.toString(2).replace("\\/", "/") : "{}";
        } catch (JSONException e) {
            return config.toString();
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(0, 1, 0, R.string.save).setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        menu.add(0, 2, 0, raw ? R.string.settings_form : R.string.settings_raw);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        switch (item.getItemId()) {
            case android.R.id.home:
                onBackPressed();
                return true;
            case 1:
                save();
                return true;
            case 2:
                if (raw) {
                    try {
                        String text = rawEditor.getText().toString();
                        config = text.trim().isEmpty() ? new JSONObject() : new JSONObject(text);
                        rawText = null;
                        raw = false;
                    } catch (JSONException e) {
                        Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show();
                        return true;
                    }
                } else {
                    raw = true;
                    rawText = null;
                }
                render();
                return true;
            default:
                return super.onOptionsItemSelected(item);
        }
    }

    private void save() {
        String text = raw ? rawEditor.getText().toString() : pretty();
        Bg.run(this, () -> {
            Herald.saveProjectSettings(path, text);
            if ("file".equals(source) && Folders.isSynced(this, path)) {
                Folders.writeBack(this, path, "herald.config.json", text.trim() + "\n");
            }
            return true;
        }, ok -> {
            dirty = false;
            Toast.makeText(this, R.string.settings_saved, Toast.LENGTH_LONG).show();
            finish();
        }, e -> Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show());
    }

    @Override
    public void onBackPressed() {
        if (!dirty && !(raw && rawEditor != null && rawText == null
                && !rawEditor.getText().toString().equals(pretty()))) {
            super.onBackPressed();
            return;
        }
        new AlertDialog.Builder(this)
                .setMessage(R.string.discard_changes)
                .setPositiveButton(R.string.discard, (d, w) -> finish())
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }
}
