package codes.herald.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Écran « Règles » : règles officielles (activer, désactiver, voir la source,
 * en faire une version locale) et « Mes règles » (règles personnelles).
 * Sur tablette large, la règle choisie s'affiche à côté de la liste.
 */
public final class RulesActivity extends Activity {
    private JSONObject data;
    private boolean customTab;
    private String category;
    private String query = "";
    private String selected;
    private boolean twoPane;
    private FrameLayout body;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (getActionBar() != null) getActionBar().setDisplayHomeAsUpEnabled(true);
        setTitle(R.string.rules);
        twoPane = V.twoPane(this);
        if (savedInstanceState != null) {
            customTab = savedInstanceState.getBoolean("custom");
            category = savedInstanceState.getString("category");
            selected = savedInstanceState.getString("selected");
        }
        body = new FrameLayout(this);
        TextView loading = V.body(this, getString(R.string.loading));
        loading.setGravity(Gravity.CENTER);
        loading.setPadding(0, V.dp(this, 48), 0, 0);
        body.addView(loading);
        setContentView(body);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("custom", customTab);
        out.putString("category", category);
        out.putString("selected", selected);
    }

    @Override
    protected void onResume() {
        super.onResume();
        load();
    }

    private void load() {
        Bg.run(this, () -> {
            Herald.init(this);
            return Herald.rules();
        }, d -> {
            data = d;
            render();
        }, e -> Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show());
    }

    private List<JSONObject> visible() {
        JSONArray all = data.optJSONArray(customTab ? "custom" : "rules");
        List<JSONObject> out = new ArrayList<>();
        String q = query.toLowerCase(Locale.ROOT);
        for (int i = 0; all != null && i < all.length(); i++) {
            JSONObject r = all.optJSONObject(i);
            if (category != null && !category.equals(r.optString("category"))) continue;
            if (!q.isEmpty() && !(r.optString("id") + " " + r.optString("title") + " " + r.optString("message"))
                    .toLowerCase(Locale.ROOT).contains(q)) continue;
            out.add(r);
        }
        return out;
    }

    private void render() {
        if (data == null) return;
        body.removeAllViews();
        View list = list();
        if (!twoPane) {
            body.addView(list);
            return;
        }
        JSONObject rule = find(selected);
        if (rule == null) {
            List<JSONObject> v = visible();
            rule = v.isEmpty() ? null : v.get(0);
            selected = rule != null ? rule.optString("id") : null;
        }
        LinearLayout split = V.row(this);
        split.setGravity(Gravity.TOP);
        split.addView(list, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 2));
        View sep = new View(this);
        sep.setBackgroundColor(getColor(R.color.border));
        split.addView(sep, new LinearLayout.LayoutParams(Math.max(1, V.dp(this, 0.5f)),
                ViewGroup.LayoutParams.MATCH_PARENT));
        ScrollView detail = new ScrollView(this);
        if (rule != null) {
            View pane = RuleActivity.pane(this, rule, customTab, this::load);
            int p = V.dp(this, 20);
            pane.setPadding(p, p / 2, p, p * 2);
            detail.addView(V.centered(this, pane, 820));
        }
        split.addView(detail, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 3));
        body.addView(split);
    }

    private JSONObject find(String id) {
        if (id == null) return null;
        for (JSONObject r : visible()) if (id.equals(r.optString("id"))) return r;
        return null;
    }

    private final List<JSONObject> rules = new ArrayList<>();
    private BaseAdapter adapter;

    private View list() {
        rules.clear();
        rules.addAll(visible());
        ListView list = new ListView(this);
        list.setDivider(null);
        list.setClipToPadding(false);
        int p = V.dp(this, 16);
        list.setPadding(p, 0, p, p * 2);

        LinearLayout header = V.column(this);
        LinearLayout tabs = V.row(this);
        TextView official = V.chip(this, getString(R.string.rules_official), !customTab);
        official.setOnClickListener(v -> {
            customTab = false;
            selected = null;
            render();
        });
        TextView mine = V.chip(this, getString(R.string.rules_mine) + " " + data.optJSONArray("custom").length(), customTab);
        mine.setOnClickListener(v -> {
            customTab = true;
            selected = null;
            render();
        });
        tabs.addView(official);
        tabs.addView(mine);
        header.addView(tabs);
        if (!customTab) {
            header.addView(V.text(this, getString(R.string.rules_summary, data.optInt("active"),
                    data.optJSONArray("rules").length(), data.optInt("overridden")), 12, R.color.ink_soft));
        }

        EditText search = new EditText(this);
        search.setHint(R.string.search_rules);
        search.setSingleLine(true);
        search.setText(query);
        search.setSelection(query.length());
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                query = s.toString();
                Bg.cancel(refresh);
                Bg.mainDelayed(refresh, 300);
            }
        });
        header.addView(search, V.matchWidth());

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = V.row(this);
        hs.addView(chips);
        TextView all = V.chip(this, getString(R.string.filter_all), category == null);
        all.setOnClickListener(v -> {
            category = null;
            render();
        });
        chips.addView(all);
        for (String c : Ui.CATEGORIES) {
            TextView chip = V.chip(this, Ui.categoryLabel(this, c), c.equals(category));
            chip.setOnClickListener(v -> {
                category = c;
                render();
            });
            chips.addView(chip);
        }
        header.addView(hs);
        header.addView(V.gap(this, 8));
        if (rules.isEmpty()) {
            TextView empty = V.body(this, getString(customTab && query.isEmpty() && category == null
                    ? R.string.rules_mine_empty : R.string.empty_filtered));
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, V.dp(this, 24), 0, 0);
            header.addView(empty);
        }
        list.addHeaderView(header, null, false);
        adapter = new BaseAdapter() {
            @Override public int getCount() { return rules.size(); }
            @Override public Object getItem(int i) { return rules.get(i); }
            @Override public long getItemId(int i) { return i; }

            @Override
            public View getView(int i, View convert, ViewGroup parent) {
                return row(rules.get(i));
            }
        };
        list.setAdapter(adapter);
        return list;
    }

    /** Recherche : seule la liste change, le champ garde le focus et le clavier. */
    private final Runnable refresh = () -> {
        rules.clear();
        rules.addAll(visible());
        if (adapter != null) adapter.notifyDataSetChanged();
    };

    private View row(JSONObject r) {
        LinearLayout row = V.row(this);
        int p = V.dp(this, 8);
        row.setPadding(p, p, p / 2, p);
        if (twoPane && r.optString("id").equals(selected)) row.setBackgroundResource(R.drawable.card_highlight);
        String severity = r.optString("severity", "info");
        row.addView(V.badge(this, Ui.severitySymbol(severity), Ui.severityColor(this, severity), 24, 11));
        LinearLayout text = V.column(this);
        LinearLayout.LayoutParams lp = V.weight(1);
        lp.leftMargin = V.dp(this, 12);
        row.addView(text, lp);
        String title = r.optString("title", "");
        text.addView(V.text(this, GroupPane.present(title) ? title : r.optString("id"), 15, R.color.ink));
        String meta = r.optString("id");
        if (r.has("category") && !r.isNull("category")) meta += " · " + Ui.categoryLabel(this, r.optString("category"));
        if (r.optBoolean("localVersion")) meta += " · " + getString(R.string.rule_local_version);
        text.addView(V.text(this, meta, 12, R.color.ink_soft));
        Switch toggle = new Switch(this);
        toggle.setChecked(r.optBoolean("enabled"));
        toggle.setOnCheckedChangeListener((b, on) -> setEnabled(r, on, customTab));
        row.addView(toggle);
        V.clickable(row);
        row.setOnClickListener(v -> {
            if (twoPane) {
                selected = r.optString("id");
                render();
            } else {
                RuleActivity.open(this, r.toString(), customTab);
            }
        });
        return row;
    }

    void setEnabled(JSONObject r, boolean on, boolean custom) {
        String id = r.optString("id");
        Bg.run(this, () -> {
            if (custom) Herald.setCustomRuleEnabled(id, on);
            else Herald.setRuleEnabled(id, on);
            return true;
        }, ok -> load(), e -> Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show());
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(0, 1, 0, R.string.rule_new).setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
        menu.add(0, 2, 0, R.string.rules_reset);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        switch (item.getItemId()) {
            case android.R.id.home:
                finish();
                return true;
            case 1:
                RuleEditActivity.open(this, "", data != null ? data.optString("template") : "");
                return true;
            case 2:
                new AlertDialog.Builder(this)
                        .setTitle(R.string.rules_reset)
                        .setMessage(R.string.rules_reset_body)
                        .setPositiveButton(R.string.reset, (d, w) -> Bg.run(this, () -> {
                            Herald.resetRules();
                            return true;
                        }, ok -> load(), e -> Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show()))
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
                return true;
            default:
                return super.onOptionsItemSelected(item);
        }
    }

    static Intent intent(Activity a) {
        return new Intent(a, RulesActivity.class);
    }
}
