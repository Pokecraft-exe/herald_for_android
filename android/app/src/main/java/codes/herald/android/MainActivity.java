package codes.herald.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

/** Accueil : les projets (barre latérale de l'app de bureau), alertes, ajout. */
public final class MainActivity extends Activity {

    /** Analyse d'un chemin, depuis Termux : {@code am start -a … -e path /sdcard/projet}. */
    public static final String ACTION_ANALYZE_PATH = "codes.herald.android.ANALYZE_PATH";
    public static final String EXTRA_PATH = "path";

    private static final int REQ_TREE = 1;
    private static final int REQ_REPORT = 2;
    private static final int REQ_STORAGE = 3;

    private LinearLayout content;
    private int unreadAlerts;
    /** Dossier en attente de l'accès au stockage. */
    private String pendingPath;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        content = V.column(this);
        int p = V.dp(this, V.isTablet(this) ? 24 : 16);
        content.setPadding(p, p / 2, p, p * 2);
        scroll.addView(V.isTablet(this) ? V.centered(this, content, 1200) : content);
        setContentView(scroll);
        if (savedInstanceState != null) pendingPath = savedInstanceState.getString("pending");
        if (savedInstanceState == null) handleIntent(getIntent());
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("pending", pendingPath);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (pendingPath != null && Folders.hasAllFilesAccess(this)) {
            String path = pendingPath;
            pendingPath = null;
            addAndAnalyze(path);
        }
        load();
    }

    private void handleIntent(Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (Intent.ACTION_VIEW.equals(action) && intent.getData() != null) {
            Intent report = new Intent(this, ReportActivity.class);
            report.setData(intent.getData());
            report.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(report);
        } else if (ACTION_ANALYZE_PATH.equals(action)) {
            String path = intent.getStringExtra(EXTRA_PATH);
            if (path == null && intent.getData() != null) path = intent.getData().getPath();
            if (path != null) addLocalFolder(path);
        }
    }

    // --- Liste ---------------------------------------------------------------

    private void load() {
        Bg.run(this, () -> {
            Herald.init(this);
            return Herald.projects();
        }, this::render, e -> renderError(e.getMessage()));
    }

    private void render(JSONObject data) {
        content.removeAllViews();
        JSONArray projects = data.optJSONArray("projects");
        unreadAlerts = data.optInt("unreadAlerts");
        invalidateOptionsMenu();
        if (projects == null || projects.length() == 0) {
            renderOnboarding();
            return;
        }
        if (unreadAlerts > 0) {
            LinearLayout banner = V.card(this);
            banner.setBackgroundResource(R.drawable.card_alert);
            banner.addView(V.heading(this, getResources().getQuantityString(
                    R.plurals.alerts_banner, unreadAlerts, unreadAlerts)));
            banner.addView(V.body(this, getString(R.string.alerts_banner_body)));
            V.clickable(banner);
            banner.setOnClickListener(v -> startActivity(new Intent(this, AlertsActivity.class)));
            content.addView(banner);
        }
        content.addView(V.section(this, getString(R.string.projects)));
        java.util.List<View> cards = new java.util.ArrayList<>();
        for (int i = 0; i < projects.length(); i++) {
            JSONObject project = projects.optJSONObject(i);
            if (project != null) cards.add(projectCard(project));
        }
        V.grid(this, content, cards, V.gridColumns(this));
        Button add = V.button(this, getString(R.string.add_folder), false);
        add.setOnClickListener(v -> pickFolder());
        LinearLayout.LayoutParams lp = V.matchWidth();
        lp.topMargin = V.dp(this, 8);
        content.addView(add, lp);
        content.addView(termuxCard());
    }

    private View projectCard(JSONObject project) {
        LinearLayout card = V.card(this);
        LinearLayout row = V.row(this);
        card.addView(row);
        String grade = project.optString("grade", "");
        boolean analyzed = project.has("score");
        TextView badge = V.badge(this, analyzed ? grade : "–", Ui.gradeColor(this, grade), 52, 20);
        row.addView(badge);

        LinearLayout text = V.column(this);
        LinearLayout.LayoutParams tl = V.weight(1);
        tl.leftMargin = V.dp(this, 14);
        row.addView(text, tl);
        text.addView(V.heading(this, project.optString("name")));
        TextView path = V.text(this, project.optString("displayPath"), 12, R.color.ink_soft);
        path.setSingleLine(true);
        path.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        text.addView(path);
        String meta;
        if (!project.optBoolean("exists", true)) {
            meta = getString(R.string.project_missing);
        } else if (analyzed) {
            meta = getString(R.string.project_meta, project.optInt("score"),
                    getResources().getQuantityString(R.plurals.issues, project.optInt("issueCount"),
                            project.optInt("issueCount")),
                    project.optString("analyzedAt"));
        } else {
            meta = getString(R.string.project_not_analyzed);
        }
        TextView m = V.text(this, meta, 13, R.color.ink_muted);
        m.setPadding(0, V.dp(this, 4), 0, 0);
        text.addView(m);

        LinearLayout side = V.column(this);
        side.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        JSONArray history = project.optJSONArray("history");
        if (history != null && history.length() > 1) {
            int[] values = new int[history.length()];
            for (int i = 0; i < values.length; i++) values[i] = history.optInt(i);
            V.Sparkline spark = new V.Sparkline(this, values, Ui.gradeColor(this, grade));
            side.addView(spark, new LinearLayout.LayoutParams(V.dp(this, 64), V.dp(this, 28)));
        }
        if (project.has("delta")) {
            int delta = project.optInt("delta");
            if (delta != 0) {
                TextView tag = V.tag(this, (delta > 0 ? "+" : "") + delta,
                        getColor(delta > 0 ? R.color.success : R.color.danger));
                side.addView(tag);
            }
        }
        row.addView(side);

        V.clickable(card);
        String projectPath = project.optString("path");
        card.setOnClickListener(v -> {
            if (analyzed) {
                ProjectActivity.open(this, projectPath);
            } else {
                AnalysisActivity.start(this, projectPath);
            }
        });
        card.setOnLongClickListener(v -> {
            confirmRemove(project.optString("name"), projectPath);
            return true;
        });
        return card;
    }

    private void confirmRemove(String name, String path) {
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.remove_project_title, name))
                .setMessage(R.string.remove_project_body)
                .setPositiveButton(R.string.remove, (d, w) -> Bg.run(this, () -> {
                    Herald.removeProject(path);
                    Folders.forget(this, path);
                    return true;
                }, ok -> load(), e -> toast(e.getMessage())))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void renderOnboarding() {
        LinearLayout box = V.column(this);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(V.dp(this, 8), V.dp(this, 24), V.dp(this, 8), 0);
        ImageView emblem = new ImageView(this);
        emblem.setImageResource(R.drawable.ic_emblem);
        box.addView(emblem, new LinearLayout.LayoutParams(V.dp(this, 112), V.dp(this, 112)));
        TextView title = V.title(this, getString(R.string.home_title));
        title.setTextSize(26);
        title.setGravity(Gravity.CENTER);
        box.addView(title);
        TextView sub = V.body(this, getString(R.string.home_subtitle));
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, V.dp(this, 8), 0, V.dp(this, 24));
        box.addView(sub);
        Button add = V.button(this, getString(R.string.add_folder), true);
        add.setOnClickListener(v -> pickFolder());
        box.addView(add, V.matchWidth());
        Button report = V.flat(this, getString(R.string.open_report));
        report.setOnClickListener(v -> pickReport());
        LinearLayout.LayoutParams lp = V.matchWidth();
        lp.topMargin = V.dp(this, 8);
        box.addView(report, lp);
        content.addView(box);
        content.addView(termuxCard());
        TextView version = V.text(this, getString(R.string.engine_version, Herald.version()), 12, R.color.ink_soft);
        version.setGravity(Gravity.CENTER);
        version.setPadding(0, V.dp(this, 16), 0, 0);
        content.addView(version);
    }

    private View termuxCard() {
        LinearLayout card = V.card(this);
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) card.getLayoutParams();
        lp.topMargin = V.dp(this, 24);
        card.addView(V.label(this, getString(R.string.termux_card_label)));
        TextView body = V.text(this, getString(R.string.termux_card_body), 15, R.color.ink);
        body.setPadding(0, V.dp(this, 6), 0, 0);
        card.addView(body);
        V.clickable(card);
        card.setOnClickListener(v -> startActivity(new Intent(this, TermuxActivity.class)));
        return card;
    }

    private void renderError(String message) {
        content.removeAllViews();
        content.addView(V.title(this, getString(R.string.error_title)));
        content.addView(V.body(this, message));
    }

    // --- Ajout d'un dossier ----------------------------------------------------

    private void pickFolder() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(i, REQ_TREE);
        } catch (RuntimeException e) {
            toast(e.getMessage());
        }
    }

    private void pickReport() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/json");
        try {
            startActivityForResult(i, REQ_REPORT);
        } catch (RuntimeException e) {
            toast(e.getMessage());
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (requestCode == REQ_REPORT) {
            Intent report = new Intent(this, ReportActivity.class);
            report.setData(uri);
            report.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(report);
        } else if (requestCode == REQ_TREE) {
            String path = Folders.pathOf(uri);
            if (path != null) {
                addLocalFolder(path);
            } else {
                // Termux, cloud… : copie synchronisée dans l'app.
                try {
                    getContentResolver().takePersistableUriPermission(uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                } catch (SecurityException e) {
                    try {
                        getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    } catch (SecurityException ignored) {
                        // Pas de permission durable : la copie ne pourra pas être resynchronisée.
                    }
                }
                addAndAnalyze(Folders.registerSynced(this, uri));
            }
        }
    }

    /** Dossier du stockage partagé : analysé sur place, avec l'accès aux fichiers. */
    private void addLocalFolder(String path) {
        if (Folders.hasAllFilesAccess(this)) {
            addAndAnalyze(path);
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.permission_title)
                .setMessage(getString(R.string.permission_body, path))
                .setPositiveButton(R.string.permission_grant, (d, w) -> {
                    pendingPath = path;
                    Folders.requestAllFilesAccess(this, REQ_STORAGE);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void addAndAnalyze(String path) {
        Bg.run(this, () -> {
            Herald.init(this);
            return Herald.addProject(path).optString("path", path);
        }, added -> AnalysisActivity.start(this, added), e -> toast(e.getMessage()));
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    // --- Menu ----------------------------------------------------------------

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(0, 1, 0, R.string.add_folder);
        menu.add(0, 2, 0, unreadAlerts > 0
                ? getString(R.string.alerts_count, unreadAlerts) : getString(R.string.alerts));
        menu.add(0, 3, 0, R.string.rules);
        menu.add(0, 4, 0, R.string.open_report);
        menu.add(0, 5, 0, R.string.termux_title);
        menu.add(0, 6, 0, R.string.action_about);
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        menu.clear();
        return onCreateOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        switch (item.getItemId()) {
            case 1: pickFolder(); return true;
            case 2: startActivity(new Intent(this, AlertsActivity.class)); return true;
            case 3: startActivity(new Intent(this, RulesActivity.class)); return true;
            case 4: pickReport(); return true;
            case 5: startActivity(new Intent(this, TermuxActivity.class)); return true;
            case 6:
                new AlertDialog.Builder(this)
                        .setTitle(R.string.app_name)
                        .setIcon(R.drawable.ic_emblem)
                        .setMessage(getString(R.string.about_text, appVersion(), Herald.version()))
                        .setPositiveButton(android.R.string.ok, null)
                        .show();
                return true;
            default:
                return super.onOptionsItemSelected(item);
        }
    }

    private String appVersion() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }
}
