package codes.herald.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Éditeur d'une règle `.herald` : la règle est vérifiée pendant la saisie
 * (lecture, identifiant libre, tests du bloc `tests`). Sur tablette, la
 * vérification est à droite de l'éditeur ; sur téléphone, dessous.
 */
public final class RuleEditActivity extends Activity {
    private static final String EXTRA_ID = "id";
    private static final String EXTRA_SOURCE = "source";

    private String own;
    private EditText editor;
    private LinearLayout checkBox;
    private boolean canSave;
    private boolean dirty;
    private final Runnable check = this::check;

    static void open(Context c, String id, String source) {
        c.startActivity(new Intent(c, RuleEditActivity.class)
                .putExtra(EXTRA_ID, id).putExtra(EXTRA_SOURCE, source));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (getActionBar() != null) getActionBar().setDisplayHomeAsUpEnabled(true);
        own = getIntent().getStringExtra(EXTRA_ID);
        if (own == null) own = "";
        setTitle(own.isEmpty() ? getString(R.string.rule_new) : own);

        editor = new EditText(this);
        editor.setTypeface(Typeface.MONOSPACE);
        editor.setTextSize(13);
        editor.setGravity(Gravity.TOP | Gravity.START);
        editor.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        editor.setHorizontallyScrolling(true);
        editor.setBackgroundColor(getColor(R.color.code_bg));
        int p = V.dp(this, 12);
        editor.setPadding(p, p, p, p);
        String source = savedInstanceState != null ? savedInstanceState.getString("text")
                : getIntent().getStringExtra(EXTRA_SOURCE);
        editor.setText(source != null ? source : "");
        editor.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                dirty = true;
                Bg.cancel(check);
                Bg.mainDelayed(check, 400);
            }
        });

        checkBox = V.column(this);
        checkBox.setPadding(p, p, p, p);
        ScrollView checkScroll = new ScrollView(this);
        checkScroll.addView(checkBox);

        LinearLayout root;
        if (V.twoPane(this)) {
            root = V.row(this);
            root.addView(editor, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 3));
            root.addView(checkScroll, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 2));
        } else {
            root = V.column(this);
            root.addView(editor, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 3));
            root.addView(checkScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 2));
        }
        setContentView(root);
        check();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("text", editor.getText().toString());
    }

    private void check() {
        String text = editor.getText().toString();
        Bg.run(this, () -> Herald.checkRule(text, own), this::showCheck,
                e -> Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show());
    }

    private void showCheck(JSONObject c) {
        canSave = c.optBoolean("canSave");
        invalidateOptionsMenu();
        checkBox.removeAllViews();
        if (c.has("error")) {
            TextView err = V.text(this, c.optString("error"), 14, R.color.danger);
            checkBox.addView(err);
        }
        JSONObject summary = c.optJSONObject("summary");
        if (summary != null) {
            checkBox.addView(V.heading(this, summary.optString("id")));
            String meta = Ui.severityLabel(this, summary.optString("severity"));
            if (!summary.isNull("category")) meta += " · " + Ui.categoryLabel(this, summary.optString("category"));
            checkBox.addView(V.text(this, meta, 12, R.color.ink_soft));
            checkBox.addView(V.body(this, summary.optString("message")));
        }
        JSONArray tests = c.optJSONArray("tests");
        if (tests != null && tests.length() > 0) {
            int failed = c.optInt("failed");
            checkBox.addView(V.section(this, failed == 0 ? getString(R.string.rule_tests_ok, tests.length())
                    : getResources().getQuantityString(R.plurals.rule_tests_failed, failed, failed, tests.length())));
            for (int i = 0; i < tests.length(); i++) {
                JSONObject t = tests.optJSONObject(i);
                boolean passed = t.optBoolean("passed");
                String line = (passed ? "✓ " : "✗ ") + t.optString("target") + "  "
                        + t.optString("code") + "  ⇒ " + (t.optBoolean("expectFlag") ? "fail" : "pass");
                TextView tv = V.mono(this, line, 12);
                tv.setTextColor(getColor(passed ? R.color.success : R.color.danger));
                tv.setPadding(0, V.dp(this, 3), 0, V.dp(this, 3));
                checkBox.addView(tv);
            }
        } else if (summary != null) {
            checkBox.addView(V.text(this, getString(R.string.rule_no_tests), 13, R.color.ink_soft));
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(0, 1, 0, R.string.save).setEnabled(canSave).setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            onBackPressed();
            return true;
        }
        if (item.getItemId() == 1) {
            String text = editor.getText().toString();
            Bg.run(this, () -> Herald.saveCustomRule(own, text), r -> {
                Toast.makeText(this, R.string.rule_saved, Toast.LENGTH_LONG).show();
                finish();
            }, e -> Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show());
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    public void onBackPressed() {
        if (!dirty) {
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
