package codes.herald.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Page d'une règle : pourquoi, comment corriger, sa source `.herald`, et
 * « Modifier » (une règle officielle modifiée devient votre version locale).
 */
public final class RuleActivity extends Activity {
    private static final String EXTRA_RULE = "rule";
    private static final String EXTRA_CUSTOM = "custom";

    static void open(Context c, String ruleJson, boolean custom) {
        c.startActivity(new Intent(c, RuleActivity.class)
                .putExtra(EXTRA_RULE, ruleJson).putExtra(EXTRA_CUSTOM, custom));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (getActionBar() != null) getActionBar().setDisplayHomeAsUpEnabled(true);
        JSONObject rule;
        try {
            rule = new JSONObject(getIntent().getStringExtra(EXTRA_RULE));
        } catch (JSONException | NullPointerException e) {
            finish();
            return;
        }
        setTitle(rule.optString("id"));
        ScrollView scroll = new ScrollView(this);
        View pane = pane(this, rule, getIntent().getBooleanExtra(EXTRA_CUSTOM, false), this::finish);
        int p = V.dp(this, 16);
        pane.setPadding(p, p / 2, p, p * 2);
        scroll.addView(V.centered(this, pane, 820));
        setContentView(scroll);
    }

    /** Détail d'une règle ; `changed` est appelé après suppression. */
    static View pane(Activity a, JSONObject r, boolean custom, Runnable changed) {
        LinearLayout col = V.column(a);
        LinearLayout head = V.card(a);
        String title = r.optString("title", "");
        head.addView(V.heading(a, GroupPane.present(title) ? title : r.optString("id")));
        String meta = r.optString("id");
        if (r.has("category") && !r.isNull("category")) meta += " · " + Ui.categoryLabel(a, r.optString("category"));
        if (r.has("severity") && !r.isNull("severity")) meta += " · " + Ui.severityLabel(a, r.optString("severity"));
        head.addView(V.text(a, meta, 12, R.color.ink_soft));
        String message = r.optString("message", "");
        if (GroupPane.present(message)) {
            TextView m = V.body(a, message);
            m.setPadding(0, V.dp(a, 8), 0, 0);
            head.addView(m);
        }
        if (r.optBoolean("localVersion")) {
            TextView t = V.text(a, a.getString(R.string.rule_local_version_body), 13, R.color.accent_text);
            t.setPadding(0, V.dp(a, 8), 0, 0);
            head.addView(t);
        }
        LinearLayout actions = V.row(a);
        Button edit = V.button(a, a.getString(R.string.edit), true);
        actions.addView(edit, V.weight(1));
        if (custom || r.optBoolean("localVersion")) {
            Button delete = V.button(a, a.getString(custom ? R.string.delete : R.string.rule_restore), false);
            LinearLayout.LayoutParams lp = V.weight(1);
            lp.leftMargin = V.dp(a, 8);
            actions.addView(delete, lp);
            delete.setOnClickListener(v -> new AlertDialog.Builder(a)
                    .setMessage(custom ? R.string.rule_delete_body : R.string.rule_restore_body)
                    .setPositiveButton(custom ? R.string.delete : R.string.rule_restore, (d, w) -> Bg.run(a, () -> {
                        Herald.deleteCustomRule(r.optString("id"));
                        return true;
                    }, ok -> changed.run(), e -> Toast.makeText(a, e.getMessage(), Toast.LENGTH_LONG).show()))
                    .setNegativeButton(android.R.string.cancel, null)
                    .show());
        }
        LinearLayout.LayoutParams alp = V.matchWidth();
        alp.topMargin = V.dp(a, 12);
        head.addView(actions, alp);
        col.addView(head);

        String why = r.optString("why", "");
        if (GroupPane.present(why)) {
            col.addView(V.section(a, a.getString(R.string.why)));
            LinearLayout card = V.card(a);
            card.addView(V.body(a, why));
            col.addView(card);
        }
        String fix = r.optString("fix", "");
        if (GroupPane.present(fix)) {
            col.addView(V.section(a, a.getString(R.string.how_to_fix)));
            LinearLayout card = V.card(a);
            card.addView(V.body(a, fix));
            col.addView(card);
        }

        col.addView(V.section(a, a.getString(R.string.rule_source)));
        TextView code = V.mono(a, a.getString(R.string.loading), 12);
        int p = V.dp(a, 12);
        code.setPadding(p, p, p, p);
        code.setTextIsSelectable(true);
        HorizontalScrollView hs = new HorizontalScrollView(a);
        hs.setBackgroundResource(R.drawable.code_block);
        hs.addView(code);
        col.addView(hs, V.matchWidth());
        final String[] source = {null};
        edit.setEnabled(false);
        Bg.run(a, () -> Herald.ruleSource(r.optString("id")), s -> {
            source[0] = s.optString("source", "");
            code.setText(GroupPane.present(source[0]) ? source[0] : a.getString(R.string.rule_no_source));
            // Une règle écrite en Rust dans le moteur n'a pas de source .herald modifiable.
            boolean dsl = hasDslRule(source[0]);
            if (!dsl) code.setText(a.getString(R.string.rule_no_source));
            edit.setEnabled(dsl || custom || r.optBoolean("localVersion"));
        }, e -> code.setText(e.getMessage()));
        edit.setOnClickListener(v -> RuleEditActivity.open(a, r.optString("id"), source[0]));
        return col;
    }

    /** Comme l'app de bureau : une règle Rust n'a qu'un commentaire pour source. */
    static boolean hasDslRule(String source) {
        if (source == null) return false;
        for (String line : source.split("\n")) {
            String t = line.trim();
            if (!t.isEmpty() && !t.startsWith("//")) return true;
        }
        return false;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }
}
