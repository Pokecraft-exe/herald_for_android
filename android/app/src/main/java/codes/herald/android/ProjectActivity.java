package codes.herald.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Un projet, avec les onglets de l'app de bureau : Vue d'ensemble, Problèmes,
 * Plan, Patterns, Code et Dépendances. Les chiffres (note projetée, points
 * d'une correction, plan) viennent du modèle de l'app de bureau.
 */
public final class ProjectActivity extends Activity {
    private static final String EXTRA_PATH = "path";
    private static final int REQ_EXPORT_PDF = 1;
    private static final int REQ_EXPORT_MD = 2;

    private static final int TAB_OVERVIEW = 0, TAB_PROBLEMS = 1, TAB_PLAN = 2, TAB_PATTERNS = 3,
            TAB_CODE = 4, TAB_DEPS = 5;

    private String path;
    private JSONObject view;
    private JSONObject report;
    private int tab;
    private LinearLayout tabStrip;
    private FrameLayout body;
    /** Tablette : rail de navigation à gauche au lieu des onglets en haut. */
    private boolean tablet;
    /** Tablette large : liste et détail côte à côte. */
    private boolean twoPane;
    private int selectedGroup = -1;

    // Problèmes
    private String categoryFilter;
    // Code
    private String codeDir = "";
    private boolean codeOnlyIssues;
    // Dépendances
    private JSONObject deps;
    private int depsFilter; // 0 vulnérables, 1 directes, 2 toutes
    private boolean depsLoading;

    static void open(Context c, String path) {
        c.startActivity(new Intent(c, ProjectActivity.class).putExtra(EXTRA_PATH, path));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        path = getIntent().getStringExtra(EXTRA_PATH);
        if (savedInstanceState != null) {
            tab = savedInstanceState.getInt("tab");
            categoryFilter = savedInstanceState.getString("category");
            codeDir = savedInstanceState.getString("codeDir", "");
            depsFilter = savedInstanceState.getInt("depsFilter");
            selectedGroup = savedInstanceState.getInt("selectedGroup", -1);
        }
        tablet = V.isTablet(this);
        twoPane = V.twoPane(this);
        if (getActionBar() != null) getActionBar().setDisplayHomeAsUpEnabled(true);
        setTitle(new File(path).getName());

        body = new FrameLayout(this);
        if (tablet) {
            // Rail de navigation à gauche, comme la barre latérale de l'app de bureau.
            LinearLayout root = V.row(this);
            root.setGravity(Gravity.TOP);
            ScrollView rail = new ScrollView(this);
            tabStrip = V.column(this);
            int p = V.dp(this, 12);
            tabStrip.setPadding(p, V.dp(this, 4), p, p);
            rail.addView(tabStrip);
            rail.setBackgroundColor(getColor(R.color.bg_surface));
            root.addView(rail, new LinearLayout.LayoutParams(V.dp(this, 220), ViewGroup.LayoutParams.MATCH_PARENT));
            root.addView(body, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
            setContentView(root);
        } else {
            LinearLayout root = V.column(this);
            HorizontalScrollView scroller = new HorizontalScrollView(this);
            scroller.setHorizontalScrollBarEnabled(false);
            tabStrip = V.row(this);
            tabStrip.setPadding(V.dp(this, 12), 0, V.dp(this, 12), V.dp(this, 8));
            scroller.addView(tabStrip);
            root.addView(scroller);
            root.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
            setContentView(root);
        }

        JSONObject cached = Session.view(path);
        if (cached != null) setView(cached);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("tab", tab);
        out.putString("category", categoryFilter);
        out.putString("codeDir", codeDir);
        out.putInt("depsFilter", depsFilter);
        out.putInt("selectedGroup", selectedGroup);
    }

    @Override
    protected void onResume() {
        super.onResume();
        load();
    }

    private void load() {
        Bg.run(this, () -> {
            Herald.init(this);
            return Herald.projectView(path);
        }, v -> {
            Session.put(path, v);
            setView(v);
        }, e -> {
            Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show();
            finish();
        });
    }

    private void setView(JSONObject v) {
        view = v;
        report = v.optJSONObject("report");
        setTitle(v.optString("name"));
        if (report == null) {
            // Jamais analysé : on lance l'analyse.
            AnalysisActivity.start(this, path);
            finish();
            return;
        }
        render();
    }

    // --- Onglets -------------------------------------------------------------

    private void renderTabs() {
        tabStrip.removeAllViews();
        int[] names = {R.string.tab_overview, R.string.tab_problems, R.string.tab_plan,
            R.string.tab_patterns, R.string.tab_code, R.string.tab_dependencies};
        if (tablet) {
            // En-tête du rail : la note et le nom du projet.
            LinearLayout head = V.row(this);
            head.setPadding(V.dp(this, 6), V.dp(this, 8), 0, V.dp(this, 16));
            String grade = report.optString("grade");
            head.addView(V.badge(this, grade, Ui.gradeColor(this, grade), 40, 16));
            LinearLayout t = V.column(this);
            LinearLayout.LayoutParams lp = V.weight(1);
            lp.leftMargin = V.dp(this, 10);
            TextView name = V.heading(this, view.optString("name"));
            name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            t.addView(name);
            t.addView(V.text(this, getString(R.string.score_value, report.optInt("score")), 12, R.color.ink_soft));
            head.addView(t, lp);
            tabStrip.addView(head);
        }
        for (int i = 0; i < names.length; i++) {
            TextView chip = tablet ? V.railItem(this, getString(names[i]), i == tab)
                    : V.chip(this, getString(names[i]), i == tab);
            final int index = i;
            chip.setOnClickListener(v -> {
                tab = index;
                render();
            });
            tabStrip.addView(chip);
        }
    }

    private void render() {
        if (report == null) return;
        renderTabs();
        body.removeAllViews();
        switch (tab) {
            case TAB_PROBLEMS: body.addView(problems()); break;
            case TAB_PLAN: body.addView(scroll(plan())); break;
            case TAB_PATTERNS: body.addView(scroll(patterns())); break;
            case TAB_CODE: body.addView(code()); break;
            case TAB_DEPS: body.addView(dependencies()); break;
            default: body.addView(scroll(overview())); break;
        }
    }

    private View scroll(View content) {
        ScrollView s = new ScrollView(this);
        int p = V.dp(this, tablet ? 24 : 16);
        content.setPadding(p, tablet ? p / 2 : 0, p, p * 2);
        s.addView(tablet ? V.centered(this, content, 1100) : content);
        return s;
    }

    // --- Vue d'ensemble ------------------------------------------------------

    private View overview() {
        LinearLayout outer = V.column(this);
        // Tablette large : deux colonnes (note et catégories | gains, paquets, historique).
        LinearLayout col = outer;
        LinearLayout right = outer;
        if (twoPane) {
            LinearLayout cols = V.row(this);
            cols.setGravity(Gravity.TOP);
            col = V.column(this);
            right = V.column(this);
            LinearLayout.LayoutParams l = V.weight(1);
            l.rightMargin = V.dp(this, 12);
            LinearLayout.LayoutParams r = V.weight(1);
            r.leftMargin = V.dp(this, 12);
            cols.addView(col, l);
            cols.addView(right, r);
            outer.addView(cols);
        }
        col.addView(scoreCard());

        // Catégories
        col.addView(V.section(this, getString(R.string.categories)));
        LinearLayout cats = V.card(this);
        JSONArray categories = report.optJSONArray("categories");
        for (int i = 0; categories != null && i < categories.length(); i++) {
            JSONObject c = categories.optJSONObject(i);
            if (i > 0) cats.addView(V.divider(this));
            cats.addView(categoryRow(c));
        }
        col.addView(cats);

        // Gains rapides (3 sur téléphone, 5 sur tablette)
        col = right;
        JSONArray quick = report.optJSONArray("quickWins");
        if (quick != null && quick.length() > 0) {
            col.addView(V.section(this, getString(R.string.quick_wins)));
            LinearLayout card = V.card(this);
            for (int i = 0; i < Math.min(quick.length(), tablet ? 5 : 3); i++) {
                JSONObject g = Session.group(path, quick.optInt(i));
                if (g == null) continue;
                if (card.getChildCount() > 0) card.addView(V.divider(this));
                card.addView(groupRow(g, false));
            }
            col.addView(card);
        }

        // Paquets d'un monorepo
        JSONArray packages = report.optJSONArray("packages");
        if (packages != null && packages.length() > 0) {
            col.addView(V.section(this, getString(R.string.packages)));
            LinearLayout card = V.card(this);
            for (int i = 0; i < packages.length(); i++) {
                JSONObject p = packages.optJSONObject(i);
                if (i > 0) card.addView(V.divider(this));
                LinearLayout row = V.row(this);
                row.addView(V.badge(this, p.optString("grade"), Ui.gradeColor(this, p.optString("grade")), 36, 13));
                LinearLayout text = V.column(this);
                LinearLayout.LayoutParams lp = V.weight(1);
                lp.leftMargin = V.dp(this, 12);
                text.addView(V.heading(this, p.optString("name")));
                text.addView(V.text(this, getString(R.string.package_meta, p.optString("path"),
                        p.optInt("score"), p.optInt("issueCount")), 12, R.color.ink_soft));
                row.addView(text, lp);
                card.addView(row);
            }
            col.addView(card);
        }

        // Historique
        JSONArray history = report.optJSONArray("history");
        if (history != null && history.length() > 0) {
            col.addView(V.section(this, getString(R.string.history)));
            LinearLayout card = V.card(this);
            if (history.length() > 1) {
                int[] values = new int[history.length()];
                for (int i = 0; i < values.length; i++) {
                    values[i] = history.optJSONObject(values.length - 1 - i).optInt("score");
                }
                card.addView(new V.Sparkline(this, values, getColor(R.color.accent)),
                        new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, V.dp(this, 64)));
            }
            for (int i = 0; i < Math.min(history.length(), tablet ? 8 : 3); i++) {
                JSONObject h = history.optJSONObject(i);
                LinearLayout row = V.row(this);
                row.setPadding(0, V.dp(this, 6), 0, 0);
                TextView when = V.text(this, h.optString("label"), 14, R.color.ink_muted);
                row.addView(when, V.weight(1));
                row.addView(V.text(this, getString(R.string.score_short, h.optInt("score"), h.optString("grade")),
                        14, R.color.ink));
                card.addView(row);
            }
            col.addView(card);
        }

        TextView meta = V.text(this, getString(R.string.analysis_meta, report.optInt("files"),
                report.optInt("languages"), report.optInt("durationMs") / 1000.0,
                report.optString("analyzedAt")), 12, R.color.ink_soft);
        meta.setPadding(V.dp(this, 4), V.dp(this, 8), 0, 0);
        outer.addView(meta);
        return outer;
    }

    private View scoreCard() {
        LinearLayout card = V.card(this);
        LinearLayout row = V.row(this);
        String grade = report.optString("grade");
        row.addView(V.badge(this, grade, Ui.gradeColor(this, grade), 76, 30));
        LinearLayout text = V.column(this);
        LinearLayout.LayoutParams lp = V.weight(1);
        lp.leftMargin = V.dp(this, 16);
        row.addView(text, lp);
        text.addView(V.label(this, view.optString("name")));
        TextView score = V.title(this, getString(R.string.score_value, report.optInt("score")));
        score.setTextSize(28);
        text.addView(score);
        int s = report.optInt("score");
        text.addView(V.bar(this, s, 100, Ui.gradeColor(this, grade)), V.matchWidth());
        if (report.has("previousScore")) {
            int delta = s - report.optInt("previousScore");
            if (delta != 0) {
                TextView d = V.text(this, getString(R.string.since_last, (delta > 0 ? "+" : "") + delta),
                        13, delta > 0 ? R.color.success : R.color.danger);
                d.setPadding(0, V.dp(this, 4), 0, 0);
                text.addView(d);
            }
        }
        card.addView(row);

        int projected = report.optInt("projected", s);
        if (projected != s) {
            card.addView(V.divider(this));
            card.addView(V.body(this, getString(R.string.projected_score, projected,
                    report.optString("projectedGrade"))));
        }
        JSONObject next = report.optJSONObject("nextGrade");
        if (next != null) {
            if (projected == s) card.addView(V.divider(this));
            TextView t = V.text(this, getResources().getQuantityString(R.plurals.next_grade,
                    next.optInt("pointsNeeded"), next.optInt("pointsNeeded"), next.optString("grade")),
                    14, R.color.accent_text);
            card.addView(t);
        }
        return card;
    }

    private View categoryRow(JSONObject c) {
        LinearLayout row = V.column(this);
        LinearLayout top = V.row(this);
        top.addView(V.text(this, c.optString("label"), 15, R.color.ink), V.weight(1));
        boolean applicable = c.optBoolean("applicable", true);
        String right = applicable
                ? getString(R.string.score_short, c.optInt("score"), c.optString("grade"))
                : getString(R.string.not_applicable);
        top.addView(V.text(this, right, 14, applicable ? R.color.ink : R.color.ink_soft));
        row.addView(top);
        if (applicable) {
            row.addView(V.bar(this, c.optInt("score"), 100, Ui.scoreColor(this, c.optInt("score"))),
                    V.matchWidth());
            int count = c.optInt("issueCount");
            if (count > 0) {
                row.addView(V.text(this, getResources().getQuantityString(R.plurals.issues, count, count),
                        12, R.color.ink_soft));
            }
        }
        V.clickable(row);
        row.setOnClickListener(v -> {
            categoryFilter = c.optString("id");
            tab = TAB_PROBLEMS;
            render();
        });
        return row;
    }

    /** Ligne d'un groupe de problèmes (règle), avec ses points. */
    private View groupRow(JSONObject g, boolean showCategory) {
        LinearLayout row = V.row(this);
        row.setPadding(0, V.dp(this, 4), 0, V.dp(this, 4));
        String severity = g.optString("severity");
        row.addView(V.badge(this, Ui.severitySymbol(severity), Ui.severityColor(this, severity), 26, 12));
        LinearLayout text = V.column(this);
        LinearLayout.LayoutParams lp = V.weight(1);
        lp.leftMargin = V.dp(this, 12);
        lp.rightMargin = V.dp(this, 8);
        row.addView(text, lp);
        TextView title = V.text(this, g.optString("title"), 15, R.color.ink);
        boolean resolved = g.optBoolean("resolved");
        if (resolved) {
            title.setPaintFlags(title.getPaintFlags() | android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);
            title.setTextColor(getColor(R.color.ink_soft));
        }
        text.addView(title);
        String meta = getResources().getQuantityString(R.plurals.occurrences, g.optInt("count"), g.optInt("count"));
        if (showCategory) meta += " · " + Ui.categoryLabel(this, g.optString("category"));
        text.addView(V.text(this, meta, 12, R.color.ink_soft));
        if (resolved) {
            row.addView(V.tag(this, getString(R.string.resolved), getColor(R.color.success)));
        } else if (g.optBoolean("review")) {
            row.addView(V.tag(this, getString(R.string.review), getColor(R.color.ink_soft)));
        } else if (g.optDouble("gain", 0) > 0) {
            row.addView(V.tag(this, g.optString("gainLabel"),
                    getColor(R.color.accent_text)));
        }
        V.clickable(row);
        int index = g.optInt("index");
        row.setOnClickListener(v -> openGroup(index));
        return row;
    }

    /** Tablette large : le détail s'affiche à côté de la liste ; sinon plein écran. */
    private void openGroup(int index) {
        if (twoPane) {
            selectedGroup = index;
            tab = TAB_PROBLEMS;
            render();
        } else {
            GroupActivity.open(this, path, index);
        }
    }

    // --- Problèmes -------------------------------------------------------------

    private View problems() {
        View list = problemList();
        if (!twoPane) return list;
        // Liste | détail, comme l'écran Problèmes de l'app de bureau.
        JSONObject selected = selectedGroup >= 0 ? Session.group(path, selectedGroup) : null;
        if (selected == null || (categoryFilter != null && !categoryFilter.equals(selected.optString("category")))) {
            selected = firstGroup();
            selectedGroup = selected != null ? selected.optInt("index") : -1;
        }
        LinearLayout split = V.row(this);
        split.setGravity(Gravity.TOP);
        split.addView(list, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 2));
        View sep = new View(this);
        sep.setBackgroundColor(getColor(R.color.border));
        split.addView(sep, new LinearLayout.LayoutParams(Math.max(1, V.dp(this, 0.5f)), ViewGroup.LayoutParams.MATCH_PARENT));
        ScrollView detail = new ScrollView(this);
        if (selected != null) {
            View pane = GroupPane.build(this, path, selected, v -> setView(v));
            int p = V.dp(this, 20);
            pane.setPadding(p, p / 2, p, p * 2);
            detail.addView(V.centered(this, pane, 820));
        } else {
            TextView empty = V.body(this, getString(R.string.select_problem));
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, V.dp(this, 48), 0, 0);
            detail.addView(empty);
        }
        split.addView(detail, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 3));
        return split;
    }

    private JSONObject firstGroup() {
        JSONArray all = report.optJSONArray("groups");
        for (int i = 0; all != null && i < all.length(); i++) {
            JSONObject g = all.optJSONObject(i);
            if (categoryFilter == null || categoryFilter.equals(g.optString("category"))) return g;
        }
        return null;
    }

    private View problemList() {
        JSONArray all = report.optJSONArray("groups");
        List<JSONObject> shown = new ArrayList<>();
        Map<String, Integer> counts = new HashMap<>();
        for (int i = 0; all != null && i < all.length(); i++) {
            JSONObject g = all.optJSONObject(i);
            counts.merge(g.optString("category"), 1, Integer::sum);
            if (categoryFilter == null || categoryFilter.equals(g.optString("category"))) shown.add(g);
        }

        ListView list = new ListView(this);
        list.setDivider(null);
        list.setClipToPadding(false);
        int p = V.dp(this, 16);
        list.setPadding(p, 0, p, p * 2);

        LinearLayout header = V.column(this);
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = V.row(this);
        hs.addView(chips);
        TextView allChip = V.chip(this, getString(R.string.filter_all), categoryFilter == null);
        allChip.setOnClickListener(v -> {
            categoryFilter = null;
            render();
        });
        chips.addView(allChip);
        for (String c : Ui.CATEGORIES) {
            Integer n = counts.get(c);
            if (n == null) continue;
            TextView chip = V.chip(this, Ui.categoryLabel(this, c) + " " + n, c.equals(categoryFilter));
            chip.setOnClickListener(v -> {
                categoryFilter = c;
                render();
            });
            chips.addView(chip);
        }
        header.addView(hs);
        header.addView(V.gap(this, 8));
        if (shown.isEmpty()) {
            TextView empty = V.body(this, getString(all == null || all.length() == 0
                    ? R.string.empty_no_issues : R.string.empty_filtered));
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, V.dp(this, 32), 0, 0);
            header.addView(empty);
        }
        list.addHeaderView(header, null, false);

        list.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return shown.size(); }
            @Override public Object getItem(int i) { return shown.get(i); }
            @Override public long getItemId(int i) { return i; }

            @Override
            public View getView(int i, View convert, ViewGroup parent) {
                JSONObject g = shown.get(i);
                LinearLayout card = V.card(ProjectActivity.this);
                int pad = V.dp(ProjectActivity.this, 12);
                card.setPadding(pad, pad, pad, pad);
                card.setLayoutParams(new ListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
                if (twoPane && g.optInt("index") == selectedGroup) {
                    card.setBackgroundResource(R.drawable.card_highlight);
                    card.setPadding(pad, pad, pad, pad);
                }
                card.addView(groupRow(g, categoryFilter == null && !twoPane));
                // Toute la carte est cliquable, pas seulement la ligne.
                V.clickable(card);
                card.setOnClickListener(v -> openGroup(g.optInt("index")));
                // Espacement entre cartes (pas de marge dans une ListView).
                LinearLayout wrap = V.column(ProjectActivity.this);
                wrap.setPadding(0, 0, 0, V.dp(ProjectActivity.this, 8));
                wrap.addView(card);
                return wrap;
            }
        });
        return list;
    }

    // --- Plan ----------------------------------------------------------------

    private View plan() {
        LinearLayout col = V.column(this);
        JSONObject plan = report.optJSONObject("plan");
        JSONArray order = plan != null ? plan.optJSONArray("order") : null;
        int quick = plan != null ? plan.optInt("quick") : 0;
        col.addView(V.gap(this, 4));
        LinearLayout intro = V.card(this);
        intro.addView(V.heading(this, getString(R.string.plan_title)));
        JSONObject next = report.optJSONObject("nextGrade");
        intro.addView(V.body(this, next != null
                ? getString(R.string.plan_intro_next, quick, next.optString("grade"))
                : getString(R.string.plan_intro)));
        col.addView(intro);
        if (order == null || order.length() == 0) {
            col.addView(V.body(this, getString(R.string.empty_no_issues)));
            return col;
        }
        for (int i = 0; i < order.length(); i++) {
            JSONObject g = Session.group(path, order.optInt(i));
            if (g == null) continue;
            if (i == quick) col.addView(V.section(this, getString(R.string.plan_then)));
            LinearLayout card = V.card(this);
            if (i < quick) card.setBackgroundResource(R.drawable.card_highlight);
            LinearLayout row = V.row(this);
            TextView step = V.badge(this, String.valueOf(i + 1),
                    getColor(i < quick ? R.color.accent : R.color.ink_soft), 28, 13);
            row.addView(step);
            View gr = groupRow(g, true);
            LinearLayout.LayoutParams lp = V.weight(1);
            lp.leftMargin = V.dp(this, 10);
            row.addView(gr, lp);
            card.addView(row);
            col.addView(card);
        }
        return col;
    }

    // --- Patterns --------------------------------------------------------------

    private View patterns() {
        LinearLayout col = V.column(this);
        col.addView(V.gap(this, 4));
        JSONArray patterns = report.optJSONArray("patterns");
        for (int i = 0; patterns != null && i < patterns.length(); i++) {
            JSONObject p = patterns.optJSONObject(i);
            LinearLayout card = V.card(this);
            LinearLayout top = V.row(this);
            top.addView(V.heading(this, p.optString("name")), V.weight(1));
            boolean ok = p.optBoolean("respected");
            top.addView(V.tag(this, ok ? getString(R.string.pattern_ok)
                    : getResources().getQuantityString(R.plurals.pattern_findings, p.optInt("count"), p.optInt("count")),
                    getColor(ok ? R.color.success : R.color.warning)));
            card.addView(top);
            if (p.has("why")) {
                TextView why = V.body(this, p.optString("why"));
                why.setPadding(0, V.dp(this, 6), 0, 0);
                card.addView(why);
            }
            JSONArray avoid = p.optJSONArray("avoid");
            JSONArray prefer = p.optJSONArray("prefer");
            if (avoid != null && prefer != null) {
                card.addView(diagram(getString(R.string.pattern_avoid), avoid, R.color.danger));
                card.addView(diagram(getString(R.string.pattern_prefer), prefer, R.color.success));
            }
            JSONArray tips = p.optJSONArray("tips");
            for (int t = 0; tips != null && t < tips.length(); t++) {
                TextView tip = V.body(this, "•  " + tips.optString(t));
                tip.setPadding(0, V.dp(this, 4), 0, 0);
                card.addView(tip);
            }
            JSONArray findings = p.optJSONArray("findings");
            if (findings != null && findings.length() > 0) {
                card.addView(V.divider(this));
                card.addView(V.label(this, getString(R.string.pattern_where)));
                for (int f = 0; f < findings.length(); f++) {
                    JSONObject fi = findings.optJSONObject(f);
                    String loc = fi.optString("file") + (fi.has("line") && !fi.isNull("line")
                            ? ":" + fi.optInt("line") : "");
                    TextView t = V.mono(this, loc, 13);
                    t.setTextColor(getColor(R.color.accent_text));
                    t.setPadding(0, V.dp(this, 6), 0, V.dp(this, 6));
                    V.clickable(t);
                    t.setOnClickListener(v -> FileActivity.open(this, path, fi.optString("file"),
                            fi.optInt("line", 0)));
                    card.addView(t);
                }
            }
            col.addView(card);
        }
        return col;
    }

    private View diagram(String title, JSONArray chains, int color) {
        LinearLayout box = V.column(this);
        box.setPadding(0, V.dp(this, 10), 0, 0);
        TextView label = V.label(this, title);
        label.setTextColor(getColor(color));
        box.addView(label);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < chains.length(); i++) {
            JSONArray chain = chains.optJSONArray(i);
            if (chain == null) continue;
            for (int j = 0; j < chain.length(); j++) {
                if (j > 0) sb.append("  →  ");
                sb.append(chain.optString(j));
            }
            if (i < chains.length() - 1) sb.append('\n');
        }
        TextView code = V.mono(this, sb.toString(), 13);
        code.setBackgroundResource(R.drawable.code_block);
        int p = V.dp(this, 10);
        code.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = V.matchWidth();
        lp.topMargin = V.dp(this, 4);
        box.addView(code, lp);
        return box;
    }

    // --- Code ----------------------------------------------------------------

    private static final List<String> HIDDEN_DIRS = Arrays.asList(".git", "node_modules", "target",
            "build", ".gradle", ".idea", "__pycache__");

    private View code() {
        // Problèmes par fichier (chemins relatifs à la racine).
        Map<String, int[]> perFile = new HashMap<>();
        JSONArray groups = report.optJSONArray("groups");
        for (int i = 0; groups != null && i < groups.length(); i++) {
            JSONObject g = groups.optJSONObject(i);
            if (g.optBoolean("resolved")) continue;
            JSONArray occ = g.optJSONArray("occurrences");
            for (int j = 0; occ != null && j < occ.length(); j++) {
                JSONObject o = occ.optJSONObject(j);
                int[] c = perFile.computeIfAbsent(o.optString("file"), k -> new int[2]);
                c[0]++;
                if ("critical".equals(o.optString("severity"))) c[1]++;
            }
        }

        File dir = new File(path, codeDir);
        File[] files = dir.listFiles();
        List<File> entries = new ArrayList<>();
        if (files != null) {
            for (File f : files) {
                if (f.isDirectory() && HIDDEN_DIRS.contains(f.getName())) continue;
                String rel = rel(f);
                if (codeOnlyIssues && count(perFile, rel, f.isDirectory())[0] == 0) continue;
                entries.add(f);
            }
        }
        entries.sort((a, b) -> {
            if (a.isDirectory() != b.isDirectory()) return a.isDirectory() ? -1 : 1;
            return a.getName().compareToIgnoreCase(b.getName());
        });

        ListView list = new ListView(this);
        list.setDivider(null);
        int p = V.dp(this, 16);
        list.setPadding(p, 0, p, p * 2);
        list.setClipToPadding(false);

        LinearLayout header = V.column(this);
        LinearLayout bar = V.row(this);
        TextView crumb = V.mono(this, codeDir.isEmpty() ? "/" : "/" + codeDir, 13);
        crumb.setTextColor(getColor(R.color.ink_muted));
        bar.addView(crumb, V.weight(1));
        TextView filter = V.chip(this, getString(R.string.code_only_issues), codeOnlyIssues);
        filter.setOnClickListener(v -> {
            codeOnlyIssues = !codeOnlyIssues;
            render();
        });
        bar.addView(filter);
        header.addView(bar);
        header.addView(V.gap(this, 8));
        if (!codeDir.isEmpty()) {
            TextView up = V.text(this, "↰  ..", 15, R.color.accent_text);
            up.setPadding(V.dp(this, 4), V.dp(this, 10), 0, V.dp(this, 10));
            V.clickable(up);
            up.setOnClickListener(v -> {
                int slash = codeDir.lastIndexOf('/');
                codeDir = slash < 0 ? "" : codeDir.substring(0, slash);
                render();
            });
            header.addView(up);
        }
        if (files == null) {
            header.addView(V.body(this, getString(R.string.code_unreadable)));
        }
        list.addHeaderView(header, null, false);

        list.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return entries.size(); }
            @Override public Object getItem(int i) { return entries.get(i); }
            @Override public long getItemId(int i) { return i; }

            @Override
            public View getView(int i, View convert, ViewGroup parent) {
                File f = entries.get(i);
                String rel = rel(f);
                LinearLayout row = V.row(ProjectActivity.this);
                row.setMinimumHeight(V.dp(ProjectActivity.this, 44));
                row.setPadding(V.dp(ProjectActivity.this, 4), 0, V.dp(ProjectActivity.this, 4), 0);
                TextView name = V.mono(ProjectActivity.this, (f.isDirectory() ? "▸ " : "   ") + f.getName(), 14);
                name.setSingleLine(true);
                name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
                if (f.isDirectory()) name.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
                row.addView(name, V.weight(1));
                int[] c = count(perFile, rel, f.isDirectory());
                if (c[0] > 0) {
                    row.addView(V.tag(ProjectActivity.this, String.valueOf(c[0]),
                            getColor(c[1] > 0 ? R.color.danger : R.color.warning)));
                }
                return row;
            }
        });
        list.setOnItemClickListener((parent, v, position, id) -> {
            Object item = parent.getItemAtPosition(position);
            if (!(item instanceof File)) return;
            File f = (File) item;
            if (f.isDirectory()) {
                codeDir = rel(f);
                render();
            } else {
                FileActivity.open(this, path, rel(f), 0);
            }
        });
        return list;
    }

    private String rel(File f) {
        String root = new File(path).getAbsolutePath();
        String abs = f.getAbsolutePath();
        return abs.length() > root.length() ? abs.substring(root.length() + 1) : "";
    }

    private static int[] count(Map<String, int[]> perFile, String rel, boolean dir) {
        if (!dir) {
            int[] c = perFile.get(rel);
            return c != null ? c : new int[2];
        }
        int[] total = new int[2];
        String prefix = rel + "/";
        for (Map.Entry<String, int[]> e : perFile.entrySet()) {
            if (e.getKey().startsWith(prefix)) {
                total[0] += e.getValue()[0];
                total[1] += e.getValue()[1];
            }
        }
        return total;
    }

    // --- Dépendances ---------------------------------------------------------

    private View dependencies() {
        if (deps == null) {
            loadDependencies(false);
            TextView loading = V.body(this, getString(R.string.loading));
            loading.setGravity(Gravity.CENTER);
            loading.setPadding(0, V.dp(this, 48), 0, 0);
            return loading;
        }
        JSONArray packages = deps.optJSONArray("packages");
        List<JSONObject> shown = new ArrayList<>();
        int vulnerable = 0, direct = 0, total = packages != null ? packages.length() : 0;
        for (int i = 0; i < total; i++) {
            JSONObject d = packages.optJSONObject(i);
            boolean vuln = d.optJSONArray("advisories") != null && d.optJSONArray("advisories").length() > 0;
            if (vuln) vulnerable++;
            if (d.optBoolean("direct")) direct++;
            if (depsFilter == 0 && !vuln) continue;
            if (depsFilter == 1 && !d.optBoolean("direct")) continue;
            shown.add(d);
        }
        // Vulnérables d'abord, puis directes, puis par nom.
        shown.sort((a, b) -> {
            int va = a.optJSONArray("advisories").length(), vb = b.optJSONArray("advisories").length();
            if ((va > 0) != (vb > 0)) return va > 0 ? -1 : 1;
            if (a.optBoolean("direct") != b.optBoolean("direct")) return a.optBoolean("direct") ? -1 : 1;
            return a.optString("name").compareToIgnoreCase(b.optString("name"));
        });

        ListView list = new ListView(this);
        list.setDivider(null);
        int p = V.dp(this, 16);
        list.setPadding(p, 0, p, p * 2);
        list.setClipToPadding(false);
        LinearLayout header = V.column(this);
        LinearLayout chips = V.row(this);
        int[] labels = {R.string.deps_vulnerable, R.string.deps_direct, R.string.deps_all};
        int[] counts = {vulnerable, direct, total};
        for (int i = 0; i < 3; i++) {
            final int f = i;
            TextView chip = V.chip(this, getString(labels[i]) + " " + counts[i], depsFilter == i);
            chip.setOnClickListener(v -> {
                depsFilter = f;
                render();
            });
            chips.addView(chip);
        }
        header.addView(chips);
        Button recheck = V.flat(this, getString(depsLoading ? R.string.loading : R.string.deps_recheck));
        recheck.setEnabled(!depsLoading);
        recheck.setOnClickListener(v -> loadDependencies(true));
        header.addView(recheck, V.wrap());
        if (shown.isEmpty()) {
            TextView empty = V.body(this, getString(total == 0 ? R.string.deps_none
                    : depsFilter == 0 ? R.string.deps_no_vuln : R.string.empty_filtered));
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, V.dp(this, 24), 0, 0);
            header.addView(empty);
        }
        list.addHeaderView(header, null, false);
        list.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return shown.size(); }
            @Override public Object getItem(int i) { return shown.get(i); }
            @Override public long getItemId(int i) { return i; }

            @Override
            public View getView(int i, View convert, ViewGroup parent) {
                return dependencyRow(shown.get(i));
            }
        });
        return list;
    }

    private View dependencyRow(JSONObject d) {
        LinearLayout row = V.row(this);
        row.setPadding(V.dp(this, 4), V.dp(this, 10), V.dp(this, 4), V.dp(this, 10));
        LinearLayout text = V.column(this);
        TextView name = V.mono(this, d.optString("name") + "  " + d.optString("version"), 14);
        text.addView(name);
        String meta = d.optString("ecosystem") + " · " + getString(d.optBoolean("direct")
                ? R.string.deps_direct_one : R.string.deps_transitive_one);
        if (!d.optBoolean("resolved", true)) meta += " · " + getString(R.string.deps_unconfirmed);
        text.addView(V.text(this, meta, 12, R.color.ink_soft));
        row.addView(text, V.weight(1));
        JSONArray adv = d.optJSONArray("advisories");
        if (adv != null && adv.length() > 0) {
            String worst = "info";
            for (int i = 0; i < adv.length(); i++) {
                String s = adv.optJSONObject(i).optString("severity");
                if ("critical".equals(s) || ("warning".equals(s) && "info".equals(worst))) worst = s;
            }
            row.addView(V.tag(this, getResources().getQuantityString(R.plurals.vulnerabilities,
                    adv.length(), adv.length()), Ui.severityColor(this, worst)));
            V.clickable(row);
            row.setOnClickListener(v -> showAdvisories(d));
        }
        return row;
    }

    private void showAdvisories(JSONObject d) {
        ScrollView scroll = new ScrollView(this);
        LinearLayout col = V.column(this);
        int p = V.dp(this, 20);
        col.setPadding(p, V.dp(this, 8), p, 0);
        scroll.addView(col);
        String fixed = d.optString("fixedVersion", "");
        if (!fixed.isEmpty() && !"null".equals(fixed)) {
            col.addView(V.body(this, getString(R.string.deps_fix_all, fixed)));
        }
        JSONArray adv = d.optJSONArray("advisories");
        for (int i = 0; adv != null && i < adv.length(); i++) {
            col.addView(AlertsActivity.advisoryView(this, adv.optJSONObject(i), false));
        }
        new AlertDialog.Builder(this)
                .setTitle(d.optString("name") + " " + d.optString("version"))
                .setView(scroll)
                .setPositiveButton(R.string.close, null)
                .show();
    }

    private void loadDependencies(boolean recheck) {
        if (depsLoading) return;
        depsLoading = true;
        if (recheck && deps != null) render();
        Bg.run(this, () -> recheck ? Herald.recheckCve(path) : Herald.dependencies(path), d -> {
            deps = d;
            depsLoading = false;
            if (tab == TAB_DEPS) render();
        }, e -> {
            depsLoading = false;
            Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show();
            if (deps == null) deps = new JSONObject();
            if (tab == TAB_DEPS) render();
        });
    }

    // --- Menu ----------------------------------------------------------------

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(0, 1, 0, R.string.action_reanalyze);
        menu.add(0, 2, 0, R.string.project_settings);
        menu.add(0, 3, 0, R.string.export_pdf);
        menu.add(0, 4, 0, R.string.export_md);
        menu.add(0, 5, 0, R.string.remove_project);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        switch (item.getItemId()) {
            case android.R.id.home: finish(); return true;
            case 1:
                AnalysisActivity.start(this, path);
                finish();
                return true;
            case 2: SettingsActivity.open(this, path); return true;
            case 3: export("pdf", REQ_EXPORT_PDF); return true;
            case 4: export("md", REQ_EXPORT_MD); return true;
            case 5:
                new AlertDialog.Builder(this)
                        .setTitle(getString(R.string.remove_project_title, view.optString("name")))
                        .setMessage(R.string.remove_project_body)
                        .setPositiveButton(R.string.remove, (d, w) -> Bg.run(this, () -> {
                            Herald.removeProject(path);
                            Folders.forget(this, path);
                            return true;
                        }, ok -> finish(), e -> Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show()))
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
                return true;
            default:
                return super.onOptionsItemSelected(item);
        }
    }

    private void export(String format, int request) {
        String date = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date());
        String name = "herald-" + view.optString("name").replaceAll("[^A-Za-z0-9._-]", "-") + "-" + date + "." + format;
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("pdf".equals(format) ? "application/pdf" : "text/markdown");
        i.putExtra(Intent.EXTRA_TITLE, name);
        try {
            startActivityForResult(i, request);
        } catch (RuntimeException e) {
            Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        String format = requestCode == REQ_EXPORT_PDF ? "pdf" : "md";
        Uri target = data.getData();
        Bg.run(this, () -> {
            File tmp = new File(getCacheDir(), "export." + format);
            Herald.export(path, format, tmp.getAbsolutePath());
            try (InputStream in = new FileInputStream(tmp);
                 OutputStream out = getContentResolver().openOutputStream(target)) {
                if (out == null) throw new java.io.IOException(target.toString());
                byte[] buf = new byte[32 * 1024];
                int n;
                while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            }
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            return true;
        }, ok -> Toast.makeText(this, R.string.exported, Toast.LENGTH_SHORT).show(),
                e -> Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show());
    }
}
