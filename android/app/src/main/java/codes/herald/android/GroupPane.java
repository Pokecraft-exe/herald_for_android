package codes.herald.android;

import android.app.Activity;
import android.content.Context;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Détail d'un groupe de problèmes (une règle) : pourquoi, comment corriger,
 * chaque occurrence avec son extrait, et « Marquer comme corrigé ». Affiché
 * seul sur téléphone (GroupActivity), à côté de la liste sur tablette.
 */
final class GroupPane {
    private GroupPane() {}

    /** Appelé quand le groupe a changé (corrigé / à corriger), vue du projet à jour. */
    interface Changed {
        void changed(JSONObject view);
    }

    static View build(Activity a, String path, JSONObject g, Changed changed) {
        LinearLayout col = V.column(a);
        LinearLayout head = V.card(a);
        LinearLayout row = V.row(a);
        String severity = g.optString("severity");
        row.addView(V.badge(a, Ui.severitySymbol(severity), Ui.severityColor(a, severity), 32, 14));
        LinearLayout text = V.column(a);
        LinearLayout.LayoutParams lp = V.weight(1);
        lp.leftMargin = V.dp(a, 12);
        row.addView(text, lp);
        text.addView(V.heading(a, g.optString("title")));
        text.addView(V.text(a, Ui.severityLabel(a, severity) + " · " + Ui.categoryLabel(a, g.optString("category"))
                + " · " + g.optString("rule") + " · "
                + a.getResources().getQuantityString(R.plurals.occurrences, g.optInt("count"), g.optInt("count")),
                12, R.color.ink_soft));
        head.addView(row);

        boolean resolved = g.optBoolean("resolved");
        if (g.optBoolean("review")) {
            head.addView(V.gap(a, 8));
            head.addView(V.text(a, a.getString(R.string.review_explained), 13, R.color.ink_muted));
        } else if (!resolved && g.optDouble("gain", 0) > 0) {
            head.addView(V.gap(a, 8));
            head.addView(V.text(a, a.getString(R.string.gain_explained, g.optString("gainLabel")),
                    14, R.color.accent_text));
        }
        Button toggle = V.button(a, a.getString(resolved ? R.string.mark_unresolved : R.string.mark_resolved), !resolved);
        int index = g.optInt("index");
        toggle.setOnClickListener(v -> {
            toggle.setEnabled(false);
            Bg.run(a, () -> Herald.toggleResolved(path, index), view -> {
                Session.put(path, view);
                changed.changed(view);
            }, e -> {
                toggle.setEnabled(true);
                Toast.makeText(a, e.getMessage(), Toast.LENGTH_LONG).show();
            });
        });
        LinearLayout.LayoutParams blp = V.matchWidth();
        blp.topMargin = V.dp(a, 12);
        head.addView(toggle, blp);
        col.addView(head);

        String why = g.optString("why", "");
        if (present(why)) {
            col.addView(V.section(a, a.getString(R.string.why)));
            LinearLayout card = V.card(a);
            card.addView(V.body(a, why));
            col.addView(card);
        }
        String fix = g.optString("fix", "");
        if (present(fix)) {
            col.addView(V.section(a, a.getString(R.string.how_to_fix)));
            LinearLayout card = V.card(a);
            card.addView(V.body(a, fix));
            col.addView(card);
        }

        col.addView(V.section(a, a.getString(R.string.occurrences_title)));
        JSONArray occ = g.optJSONArray("occurrences");
        for (int i = 0; occ != null && i < occ.length(); i++) {
            col.addView(occurrence(a, path, occ.optJSONObject(i)));
        }
        return col;
    }

    static boolean present(String s) {
        return s != null && !s.isEmpty() && !"null".equals(s);
    }

    private static View occurrence(Activity a, String path, JSONObject o) {
        LinearLayout card = V.card(a);
        boolean hasLine = o.has("line") && !o.isNull("line");
        int line = hasLine ? o.optInt("line") : 0;
        TextView loc = V.mono(a, o.optString("file") + (hasLine ? ":" + line : ""), 13);
        loc.setTextColor(a.getColor(R.color.accent_text));
        V.clickable(loc);
        loc.setOnClickListener(v -> FileActivity.open(a, path, o.optString("file"), line));
        card.addView(loc);
        String explanation = o.optString("explanation", "");
        if (present(explanation)) {
            TextView t = V.body(a, explanation);
            t.setPadding(0, V.dp(a, 6), 0, 0);
            card.addView(t);
        }
        JSONObject snippet = o.optJSONObject("snippet");
        if (snippet != null) {
            View code = snippet(a, snippet, line);
            LinearLayout.LayoutParams lp = V.matchWidth();
            lp.topMargin = V.dp(a, 8);
            card.addView(code, lp);
            code.setOnClickListener(v -> FileActivity.open(a, path, o.optString("file"), line));
        }
        String fix = o.optString("fix", "");
        if (present(fix)) {
            TextView t = V.text(a, a.getString(R.string.suggestion, fix), 13, R.color.ink_muted);
            t.setPadding(0, V.dp(a, 6), 0, 0);
            card.addView(t);
        }
        String refs = o.optString("references", "");
        if (present(refs)) {
            TextView t = V.text(a, refs, 12, R.color.ink_soft);
            t.setPadding(0, V.dp(a, 6), 0, 0);
            card.addView(t);
        }
        return card;
    }

    /** Extrait de code numéroté, la ligne du problème surlignée. */
    static View snippet(Context c, JSONObject snippet, int highlight) {
        int start = snippet.optInt("start", 1);
        JSONArray lines = snippet.optJSONArray("lines");
        SpannableStringBuilder sb = new SpannableStringBuilder();
        int last = start + (lines != null ? lines.length() : 0) - 1;
        int width = String.valueOf(Math.max(last, 1)).length();
        for (int i = 0; lines != null && i < lines.length(); i++) {
            int n = start + i;
            int lineStart = sb.length();
            String num = String.format(java.util.Locale.ROOT, "%" + width + "d  ", n);
            sb.append(num);
            sb.setSpan(new ForegroundColorSpan(c.getColor(R.color.code_line_number)), lineStart,
                    lineStart + num.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.append(lines.optString(i).replace("\t", "    "));
            if (n == highlight) {
                sb.setSpan(new BackgroundColorSpan(c.getColor(R.color.code_highlight)), lineStart,
                        sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            if (i < lines.length() - 1) sb.append('\n');
        }
        TextView code = V.mono(c, sb, 12);
        int p = V.dp(c, 10);
        code.setPadding(p, p, p, p);
        HorizontalScrollView hs = new HorizontalScrollView(c);
        hs.setBackgroundResource(R.drawable.code_block);
        hs.addView(code);
        return hs;
    }
}
