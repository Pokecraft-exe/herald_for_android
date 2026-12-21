package codes.herald.android;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Écran « Alertes » : vulnérabilités (OSV) qui touchent les dépendances des projets. */
public final class AlertsActivity extends Activity {
    private ScrollView scroll;
    private boolean unreadOnly;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (getActionBar() != null) getActionBar().setDisplayHomeAsUpEnabled(true);
        setTitle(R.string.alerts);
        scroll = new ScrollView(this);
        setContentView(scroll);
    }

    @Override
    protected void onResume() {
        super.onResume();
        load();
    }

    private void load() {
        Bg.run(this, () -> {
            Herald.init(this);
            return Herald.alerts();
        }, this::render, e -> Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show());
    }

    private void render(JSONObject data) {
        LinearLayout col = V.column(this);
        int p = V.dp(this, V.isTablet(this) ? 24 : 16);
        col.setPadding(p, p / 2, p, p * 2);
        JSONArray all = data.optJSONArray("alerts");
        LinearLayout chips = V.row(this);
        TextView every = V.chip(this, getString(R.string.filter_all), !unreadOnly);
        every.setOnClickListener(v -> {
            unreadOnly = false;
            render(data);
        });
        TextView unread = V.chip(this, getString(R.string.alerts_unread) + " " + data.optInt("unread"), unreadOnly);
        unread.setOnClickListener(v -> {
            unreadOnly = true;
            render(data);
        });
        chips.addView(every);
        chips.addView(unread);
        col.addView(chips);
        col.addView(V.gap(this, 12));

        List<View> cards = new ArrayList<>();
        for (int i = 0; all != null && i < all.length(); i++) {
            JSONObject a = all.optJSONObject(i);
            if (unreadOnly && a.optBoolean("read")) continue;
            LinearLayout card = V.card(this);
            TextView project = V.label(this, a.optString("project"));
            card.addView(project);
            card.addView(advisoryView(this, a, true));
            if (!a.optBoolean("read")) {
                TextView mark = V.text(this, getString(R.string.mark_read), 14, R.color.accent_text);
                mark.setPadding(0, V.dp(this, 10), 0, 0);
                V.clickable(mark);
                mark.setOnClickListener(v -> Bg.run(this, () -> {
                    Herald.markAlertRead(a.optString("osv_id"), a.optString("project_path"));
                    return true;
                }, ok -> load(), e -> Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show()));
                card.addView(mark);
            }
            cards.add(card);
        }
        if (cards.isEmpty()) {
            TextView empty = V.body(this, getString(R.string.alerts_empty));
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, V.dp(this, 48), 0, 0);
            col.addView(empty);
        }
        V.grid(this, col, cards, V.isTablet(this) ? 2 : 1);
        scroll.removeAllViews();
        scroll.addView(V.isTablet(this) ? V.centered(this, col, 1200) : col);
    }

    /** Une vulnérabilité : identifiant, gravité, résumé, version corrigée, lien. */
    static View advisoryView(Context c, JSONObject a, boolean withPackage) {
        LinearLayout box = V.column(c);
        box.setPadding(0, V.dp(c, 8), 0, V.dp(c, 4));
        LinearLayout top = V.row(c);
        TextView id = V.heading(c, a.optString("id"));
        top.addView(id, V.weight(1));
        String severity = a.optString("severity");
        String label = Ui.severityLabel(c, severity);
        if (!a.isNull("cvss") && a.has("cvss")) {
            label += String.format(java.util.Locale.FRANCE, " · CVSS %.1f", a.optDouble("cvss"));
        }
        top.addView(V.tag(c, label, Ui.severityColor(c, severity)));
        box.addView(top);
        if (withPackage) {
            box.addView(V.mono(c, a.optString("upgrade"), 13));
        }
        String summary = a.optString("summary", "");
        if (GroupPane.present(summary)) {
            TextView s = V.body(c, summary);
            s.setPadding(0, V.dp(c, 4), 0, 0);
            box.addView(s);
        }
        String meta = a.optString("ecosystem");
        String published = a.optString("published", "");
        if (GroupPane.present(published)) meta += " · " + c.getString(R.string.published_on, published);
        if (!a.optBoolean("confirmed", true)) meta += " · " + c.getString(R.string.deps_unconfirmed);
        box.addView(V.text(c, meta, 12, R.color.ink_soft));
        String url = a.optString("url", "");
        if (GroupPane.present(url)) {
            TextView link = V.text(c, c.getString(R.string.open_advisory), 14, R.color.accent_text);
            link.setPadding(0, V.dp(c, 6), 0, 0);
            V.clickable(link);
            link.setOnClickListener(v -> {
                try {
                    c.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                } catch (RuntimeException e) {
                    Toast.makeText(c, url, Toast.LENGTH_LONG).show();
                }
            });
            box.addView(link);
        }
        return box;
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(0, 1, 0, R.string.mark_all_read);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        if (item.getItemId() == 1) {
            Bg.run(this, () -> {
                Herald.markAllAlertsRead();
                return true;
            }, ok -> load(), e -> Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show());
            return true;
        }
        return super.onOptionsItemSelected(item);
    }
}
