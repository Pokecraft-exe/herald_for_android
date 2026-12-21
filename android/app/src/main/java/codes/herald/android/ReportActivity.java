package codes.herald.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Rapport JSON produit par la ligne de commande (`herald . --json --open`
 * dans Termux) : note, catégories, problèmes regroupés par règle. Lecture seule.
 */
public final class ReportActivity extends Activity {
    private ScrollView scroll;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (getActionBar() != null) getActionBar().setDisplayHomeAsUpEnabled(true);
        setTitle(R.string.report_title);
        scroll = new ScrollView(this);
        setContentView(scroll);
        Uri uri = getIntent().getData();
        if (uri == null) {
            finish();
            return;
        }
        Bg.run(this, () -> {
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                if (in == null) throw new java.io.IOException(uri.toString());
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[32 * 1024];
                int n;
                while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
                JSONObject r = new JSONObject(out.toString("UTF-8"));
                if (!r.has("score") || !r.has("issues")) throw new Exception(getString(R.string.report_invalid));
                return r;
            }
        }, this::render, e -> {
            TextView t = V.body(this, getString(R.string.report_invalid) + "\n\n" + e.getMessage());
            int p = V.dp(this, 16);
            t.setPadding(p, p, p, p);
            scroll.addView(t);
        });
    }

    private void render(JSONObject r) {
        setTitle(r.optString("project", getString(R.string.report_title)));
        boolean twoPane = V.twoPane(this);
        LinearLayout outer = V.column(this);
        int p = V.dp(this, V.isTablet(this) ? 24 : 16);
        outer.setPadding(p, p / 2, p, p * 2);
        LinearLayout left = outer, right = outer;
        if (twoPane) {
            LinearLayout cols = V.row(this);
            cols.setGravity(Gravity.TOP);
            left = V.column(this);
            right = V.column(this);
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2);
            l.rightMargin = V.dp(this, 12);
            LinearLayout.LayoutParams rr = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 3);
            rr.leftMargin = V.dp(this, 12);
            cols.addView(left, l);
            cols.addView(right, rr);
            outer.addView(cols);
        }

        // Note
        LinearLayout card = V.card(this);
        LinearLayout row = V.row(this);
        String grade = r.optString("grade");
        row.addView(V.badge(this, grade, Ui.gradeColor(this, grade), 64, 26));
        LinearLayout text = V.column(this);
        LinearLayout.LayoutParams tl = V.weight(1);
        tl.leftMargin = V.dp(this, 16);
        row.addView(text, tl);
        text.addView(V.label(this, r.optString("project")));
        TextView score = V.title(this, getString(R.string.score_value, r.optInt("score")));
        score.setTextSize(26);
        text.addView(score);
        if (r.has("previousScore")) {
            int delta = r.optInt("score") - r.optInt("previousScore");
            if (delta != 0) text.addView(V.text(this, getString(R.string.since_last, (delta > 0 ? "+" : "") + delta),
                    13, delta > 0 ? R.color.success : R.color.danger));
        }
        card.addView(row);
        card.addView(V.gap(this, 8));
        card.addView(V.text(this, r.optString("path"), 12, R.color.ink_soft));
        card.addView(V.text(this, getString(R.string.report_meta, r.optInt("files"),
                r.optInt("durationMs") / 1000.0), 12, R.color.ink_soft));
        left.addView(card);

        // Catégories
        JSONArray cats = r.optJSONArray("categories");
        if (cats != null && cats.length() > 0) {
            left.addView(V.section(this, getString(R.string.categories)));
            LinearLayout cc = V.card(this);
            for (int i = 0; i < cats.length(); i++) {
                JSONObject c = cats.optJSONObject(i);
                if (i > 0) cc.addView(V.divider(this));
                LinearLayout top = V.row(this);
                top.addView(V.text(this, c.optString("label"), 15, R.color.ink), V.weight(1));
                boolean applicable = c.optBoolean("applicable", true);
                top.addView(V.text(this, applicable ? getString(R.string.score_short, c.optInt("score"), c.optString("grade"))
                        : getString(R.string.not_applicable), 14, R.color.ink));
                cc.addView(top);
                if (applicable) cc.addView(V.bar(this, c.optInt("score"), 100, Ui.scoreColor(this, c.optInt("score"))),
                        V.matchWidth());
            }
            left.addView(cc);
        }

        // Problèmes par règle, les plus graves d'abord.
        JSONArray issues = r.optJSONArray("issues");
        Map<String, List<JSONObject>> byRule = new LinkedHashMap<>();
        for (String sev : new String[] {"critical", "warning", "info"}) {
            for (int i = 0; issues != null && i < issues.length(); i++) {
                JSONObject is = issues.optJSONObject(i);
                if (!sev.equals(is.optString("severity"))) continue;
                byRule.computeIfAbsent(is.optString("rule"), k -> new ArrayList<>()).add(is);
            }
        }
        right.addView(V.section(this, getResources().getQuantityString(R.plurals.issues,
                issues != null ? issues.length() : 0, issues != null ? issues.length() : 0)));
        if (byRule.isEmpty()) {
            LinearLayout empty = V.card(this);
            empty.addView(V.body(this, getString(R.string.empty_no_issues)));
            right.addView(empty);
        }
        for (Map.Entry<String, List<JSONObject>> e : byRule.entrySet()) {
            right.addView(ruleCard(e.getValue()));
        }
        scroll.removeAllViews();
        scroll.addView(V.isTablet(this) ? V.centered(this, outer, 1300) : outer);
    }

    private View ruleCard(List<JSONObject> list) {
        JSONObject first = list.get(0);
        LinearLayout card = V.card(this);
        LinearLayout row = V.row(this);
        String severity = first.optString("severity");
        row.addView(V.badge(this, Ui.severitySymbol(severity), Ui.severityColor(this, severity), 26, 12));
        LinearLayout text = V.column(this);
        LinearLayout.LayoutParams lp = V.weight(1);
        lp.leftMargin = V.dp(this, 12);
        row.addView(text, lp);
        text.addView(V.text(this, first.optString("title"), 15, R.color.ink));
        text.addView(V.text(this, first.optString("rule") + " · " + Ui.categoryLabel(this, first.optString("category"))
                + " · " + getResources().getQuantityString(R.plurals.occurrences, list.size(), list.size()),
                12, R.color.ink_soft));
        card.addView(row);
        LinearLayout details = V.column(this);
        details.setVisibility(View.GONE);
        for (JSONObject is : list) {
            String loc = is.optString("file") + (is.has("line") ? ":" + is.optInt("line") : "");
            TextView t = V.mono(this, loc, 13);
            t.setTextColor(getColor(R.color.accent_text));
            t.setPadding(0, V.dp(this, 8), 0, V.dp(this, 4));
            V.clickable(t);
            t.setOnClickListener(v -> showIssue(is));
            details.addView(t);
            String ex = is.optString("explanation", "");
            if (GroupPane.present(ex)) details.addView(V.text(this, ex, 13, R.color.ink_muted));
        }
        card.addView(details);
        V.clickable(card);
        card.setOnClickListener(v -> details.setVisibility(details.getVisibility() == View.GONE ? View.VISIBLE : View.GONE));
        return card;
    }

    private void showIssue(JSONObject is) {
        StringBuilder sb = new StringBuilder();
        String ex = is.optString("explanation", "");
        if (GroupPane.present(ex)) sb.append(ex).append("\n\n");
        String fix = is.optString("fix", "");
        if (GroupPane.present(fix)) sb.append(getString(R.string.suggestion, fix));
        new AlertDialog.Builder(this)
                .setTitle(is.optString("title"))
                .setMessage(sb.length() > 0 ? sb.toString().trim() : is.optString("file"))
                .setPositiveButton(R.string.close, null)
                .show();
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
