package codes.herald.android;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Écran principal : accueil, progression de l'analyse et rapport. */
public final class MainActivity extends Activity implements AnalysisSession.Listener {

    /** Analyse d'un chemin, depuis Termux : {@code am start -a … -e path /sdcard/projet}. */
    public static final String ACTION_ANALYZE_PATH = "codes.herald.android.ANALYZE_PATH";
    public static final String EXTRA_PATH = "path";

    private static final int REQ_TREE = 1;
    private static final int REQ_FILE = 2;
    private static final int REQ_REPORT = 3;
    private static final int REQ_EXPORT = 4;
    private static final int REQ_STORAGE = 5;

    private static final String PREFS = "herald";
    private static final String PREF_LAST_TREE = "last_tree";
    private static final String PREF_LAST_TREE_NAME = "last_tree_name";

    private final AnalysisSession session = AnalysisSession.get();

    private View home;
    private View progress;
    private ListView results;
    private TextView progressTitle;
    private TextView progressDetail;
    private ProgressBar progressBar;
    private Button reanalyze;

    private View header;
    private Spinner categoryFilter;
    private Spinner severityFilter;
    private ResultAdapter adapter;
    private final List<String> categoryKeys = new ArrayList<>();
    private Report shownReport;
    private String pendingPath;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        home = findViewById(R.id.home);
        progress = findViewById(R.id.progress);
        results = findViewById(R.id.results);
        progressTitle = findViewById(R.id.progress_title);
        progressDetail = findViewById(R.id.progress_detail);
        progressBar = findViewById(R.id.progress_bar);
        reanalyze = findViewById(R.id.reanalyze);

        findViewById(R.id.analyze_folder).setOnClickListener(v -> pickFolder());
        findViewById(R.id.analyze_file).setOnClickListener(v -> pickFile(REQ_FILE, "*/*"));
        findViewById(R.id.open_report).setOnClickListener(v -> pickFile(REQ_REPORT, "application/json"));
        findViewById(R.id.termux_card).setOnClickListener(
                v -> startActivity(new Intent(this, TermuxActivity.class)));
        findViewById(R.id.cancel).setOnClickListener(v -> session.cancel());
        reanalyze.setOnClickListener(v -> reanalyzeLast());

        TextView version = findViewById(R.id.engine_version);
        try {
            version.setText(getString(R.string.engine_version, HeraldNative.version()));
        } catch (UnsatisfiedLinkError e) {
            version.setText(e.getMessage());
        }

        header = LayoutInflater.from(this).inflate(R.layout.results_header, results, false);
        results.addHeaderView(header, null, false);
        adapter = new ResultAdapter(this);
        results.setAdapter(adapter);
        results.setOnItemClickListener((parent, view, position, id) -> {
            Object item = parent.getItemAtPosition(position);
            if (item instanceof Report.Issue) showIssue((Report.Issue) item);
        });
        categoryFilter = header.findViewById(R.id.filter_category);
        severityFilter = header.findViewById(R.id.filter_severity);
        AdapterView.OnItemSelectedListener refilter = new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                applyFilters();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        };
        categoryFilter.setOnItemSelectedListener(refilter);
        severityFilter.setOnItemSelectedListener(refilter);
        severityFilter.setAdapter(spinnerAdapter(new String[] {
            getString(R.string.filter_all_severities),
            getString(R.string.severity_error),
            getString(R.string.severity_warning),
            getString(R.string.severity_info),
        }));

        if (savedInstanceState == null) handleIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    @Override
    protected void onStart() {
        super.onStart();
        session.setListener(this);
        updateReanalyzeButton();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Retour des réglages « accès à tous les fichiers ».
        if (pendingPath != null && hasStorageAccess()) {
            String path = pendingPath;
            pendingPath = null;
            session.analyzePath(path);
        }
    }

    @Override
    protected void onStop() {
        session.setListener(null);
        super.onStop();
    }

    @Override
    public void onBackPressed() {
        if (session.isBusy()) {
            session.cancel();
        } else if (session.phase != AnalysisSession.Phase.IDLE) {
            session.reset();
        } else {
            super.onBackPressed();
        }
    }

    // --- Intents entrants -------------------------------------------------

    private void handleIntent(Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (Intent.ACTION_VIEW.equals(action) && intent.getData() != null) {
            session.openReport(getContentResolver(), intent.getData());
        } else if (Intent.ACTION_SEND.equals(action)) {
            Uri stream = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if (stream != null) session.analyzeDocument(getContentResolver(), stream);
        } else if (ACTION_ANALYZE_PATH.equals(action)) {
            String path = intent.getStringExtra(EXTRA_PATH);
            if (path == null && intent.getData() != null) path = intent.getData().getPath();
            if (path != null) analyzePath(path);
        }
    }

    private void analyzePath(String path) {
        if (hasStorageAccess()) {
            session.analyzePath(path);
        } else {
            askStorageAccess(path);
        }
    }

    private boolean hasStorageAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return Environment.isExternalStorageManager();
        }
        return checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void askStorageAccess(String path) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.permission_title)
                .setMessage(getString(R.string.permission_body, path))
                .setPositiveButton(R.string.permission_grant, (d, w) -> {
                    pendingPath = path;
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        Intent i = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                Uri.parse("package:" + getPackageName()));
                        try {
                            startActivity(i);
                        } catch (ActivityNotFoundException e) {
                            startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
                        }
                    } else {
                        requestPermissions(new String[] {Manifest.permission.READ_EXTERNAL_STORAGE}, REQ_STORAGE);
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        // La reprise se fait dans onResume, si l'accès a été accordé.
    }

    // --- Choix des fichiers (Storage Access Framework) ---------------------

    private void pickFolder() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startForResult(i, REQ_TREE);
    }

    private void pickFile(int request, String mime) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(mime);
        startForResult(i, request);
    }

    private void startForResult(Intent i, int request) {
        try {
            startActivityForResult(i, request);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        switch (requestCode) {
            case REQ_TREE:
                rememberTree(uri);
                session.analyzeTree(getContentResolver(), uri);
                break;
            case REQ_FILE:
                session.analyzeDocument(getContentResolver(), uri);
                break;
            case REQ_REPORT:
                session.openReport(getContentResolver(), uri);
                break;
            case REQ_EXPORT:
                exportTo(uri);
                break;
            default:
                break;
        }
    }

    private void rememberTree(Uri tree) {
        try {
            getContentResolver().takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException ignored) {
            // Fournisseur sans permission persistante : pas de « Réanalyser » après redémarrage.
        }
        String name = SourceCollector.queryName(getContentResolver(),
                android.provider.DocumentsContract.buildDocumentUriUsingTree(tree,
                        android.provider.DocumentsContract.getTreeDocumentId(tree)), "folder");
        prefs().edit().putString(PREF_LAST_TREE, tree.toString()).putString(PREF_LAST_TREE_NAME, name).apply();
        updateReanalyzeButton();
    }

    private void reanalyzeLast() {
        String last = prefs().getString(PREF_LAST_TREE, null);
        if (last != null) session.analyzeTree(getContentResolver(), Uri.parse(last));
    }

    private void updateReanalyzeButton() {
        String name = prefs().getString(PREF_LAST_TREE_NAME, null);
        boolean has = prefs().getString(PREF_LAST_TREE, null) != null && name != null;
        reanalyze.setVisibility(has ? View.VISIBLE : View.GONE);
        if (has) reanalyze.setText(getString(R.string.reanalyze_named, name));
    }

    private SharedPreferences prefs() {
        return getSharedPreferences(PREFS, MODE_PRIVATE);
    }

    // --- Affichage ---------------------------------------------------------

    @Override
    public void onSessionChanged(AnalysisSession s) {
        home.setVisibility(s.phase == AnalysisSession.Phase.IDLE || s.phase == AnalysisSession.Phase.FAILED
                ? View.VISIBLE : View.GONE);
        progress.setVisibility(s.isBusy() ? View.VISIBLE : View.GONE);
        results.setVisibility(s.phase == AnalysisSession.Phase.DONE ? View.VISIBLE : View.GONE);

        switch (s.phase) {
            case SCANNING:
                progressTitle.setText(R.string.progress_scanning);
                progressBar.setIndeterminate(true);
                progressDetail.setText(s.total > 0 ? getString(R.string.progress_found, s.total) : "");
                break;
            case ANALYZING:
                progressTitle.setText(R.string.progress_analyzing);
                if (s.total > 0) {
                    progressBar.setIndeterminate(false);
                    progressBar.setMax(s.total);
                    progressBar.setProgress(s.done);
                    progressDetail.setText(getString(R.string.progress_files, s.done, s.total));
                } else {
                    progressBar.setIndeterminate(true);
                    progressDetail.setText("");
                }
                break;
            case DONE:
                if (s.report != shownReport) showReport(s.report);
                break;
            case FAILED:
                showFailure(s);
                break;
            default:
                shownReport = null;
                break;
        }
        setTitle(s.phase == AnalysisSession.Phase.DONE && s.report != null ? s.report.label : getString(R.string.app_name));
        if (getActionBar() != null) {
            getActionBar().setDisplayHomeAsUpEnabled(s.phase == AnalysisSession.Phase.DONE);
        }
        invalidateOptionsMenu();
    }

    private void showFailure(AnalysisSession s) {
        if (s.deniedPath != null) {
            String path = s.deniedPath;
            s.reset();
            askStorageAccess(path);
            return;
        }
        String message;
        if (s.error == null) {
            message = getString(R.string.error_no_files);
        } else if (s.errorNotAReport) {
            message = getString(R.string.error_not_report);
        } else {
            message = s.error;
        }
        s.reset();
        new AlertDialog.Builder(this)
                .setTitle(R.string.error_title)
                .setMessage(message)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private void showReport(Report r) {
        shownReport = r;
        TextView grade = header.findViewById(R.id.grade);
        int color = Ui.gradeColor(this, r.grade);
        grade.setText(r.grade);
        grade.setBackgroundTintList(ColorStateList.valueOf(color));
        ((TextView) header.findViewById(R.id.root_label)).setText(r.label);
        ((TextView) header.findViewById(R.id.score)).setText(getString(R.string.score_value, r.score));
        ProgressBar bar = header.findViewById(R.id.score_bar);
        bar.setProgress(r.score);
        bar.setProgressTintList(ColorStateList.valueOf(color));
        ((TextView) header.findViewById(R.id.summary)).setText(getResources().getQuantityString(
                R.plurals.summary, r.totalIssues(), r.totalIssues(), r.fileCount));

        setCount(R.id.count_errors, R.plurals.count_errors, r.errors, "error");
        setCount(R.id.count_warnings, R.plurals.count_warnings, r.warnings, "warning");
        setCount(R.id.count_infos, R.plurals.count_infos, r.infos, "info");

        // Catégories présentes, avec leur nombre de relevés.
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Report.Issue i : r.issues) counts.merge(i.category, 1, Integer::sum);
        categoryKeys.clear();
        categoryKeys.add(null);
        List<String> labels = new ArrayList<>();
        labels.add(getString(R.string.filter_all_categories));
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            categoryKeys.add(e.getKey());
            labels.add(Ui.categoryLabel(this, e.getKey()) + " (" + e.getValue() + ")");
        }
        categoryFilter.setAdapter(spinnerAdapter(labels.toArray(new String[0])));
        categoryFilter.setSelection(0);
        severityFilter.setSelection(0);
        applyFilters();
        results.setSelection(0);
    }

    private void setCount(int viewId, int plural, int count, String severity) {
        TextView v = header.findViewById(viewId);
        SpannableStringBuilder sb = new SpannableStringBuilder();
        sb.append("● ");
        sb.setSpan(new ForegroundColorSpan(Ui.severityColor(this, severity)), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.append(getResources().getQuantityString(plural, count, count));
        v.setText(sb);
    }

    private void applyFilters() {
        Report r = shownReport;
        if (r == null) return;
        int ci = categoryFilter.getSelectedItemPosition();
        String category = ci > 0 && ci < categoryKeys.size() ? categoryKeys.get(ci) : null;
        int si = severityFilter.getSelectedItemPosition();
        String severity = si == 1 ? "error" : si == 2 ? "warning" : si == 3 ? "info" : null;
        List<Report.Issue> shown = new ArrayList<>();
        for (Report.Issue i : r.issues) {
            if (category != null && !category.equals(i.category)) continue;
            if (severity != null && !severity.equals(i.severity)) continue;
            shown.add(i);
        }
        adapter.setIssues(r, shown);
        TextView empty = header.findViewById(R.id.empty);
        if (shown.isEmpty()) {
            empty.setVisibility(View.VISIBLE);
            empty.setText(r.issues.isEmpty() ? R.string.empty_no_issues : R.string.empty_filtered);
        } else {
            empty.setVisibility(View.GONE);
        }
    }

    private ArrayAdapter<String> spinnerAdapter(String[] items) {
        ArrayAdapter<String> a = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, items);
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        return a;
    }

    private void showIssue(Report.Issue issue) {
        View v = LayoutInflater.from(this).inflate(R.layout.dialog_issue, null);
        TextView tags = v.findViewById(R.id.detail_tags);
        SpannableStringBuilder t = new SpannableStringBuilder();
        t.append(Ui.severityName(this, issue.severity));
        t.setSpan(new ForegroundColorSpan(Ui.severityColor(this, issue.severity)), 0, t.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        t.append("  ·  ").append(Ui.categoryLabel(this, issue.category)).append("  ·  ").append(issue.rule);
        tags.setText(t);
        ((TextView) v.findViewById(R.id.detail_message)).setText(issue.message);
        ((TextView) v.findViewById(R.id.detail_location)).setText(
                getString(R.string.detail_location,
                        shownReport != null ? shownReport.displayPath(issue.path) : issue.path,
                        issue.line, issue.column));

        TextView code = v.findViewById(R.id.detail_code);
        String source = shownReport != null ? shownReport.sources.get(issue.path) : null;
        if (source != null) {
            code.setText(snippet(source, issue.line));
        } else {
            code.setText(R.string.detail_no_source);
            code.setTypeface(Typeface.DEFAULT);
        }

        new AlertDialog.Builder(this)
                .setView(v)
                .setPositiveButton(R.string.close, null)
                .setNeutralButton(R.string.copy, (d, w) -> copy(shownReport.locationLine(issue)))
                .show();
    }

    /** Quelques lignes autour de {@code line} (comptée à partir de 1), numérotées, la ligne surlignée. */
    private CharSequence snippet(String source, int line) {
        String[] lines = source.split("\n", -1);
        int from = Math.max(1, line - 4);
        int to = Math.min(lines.length, Math.max(line, 1) + 4);
        int width = String.valueOf(to).length();
        SpannableStringBuilder sb = new SpannableStringBuilder();
        for (int n = from; n <= to; n++) {
            int start = sb.length();
            String number = String.format("%" + width + "d  ", n);
            sb.append(number);
            sb.setSpan(new ForegroundColorSpan(getColor(R.color.code_line_number)), start,
                    start + number.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.append(lines[n - 1].replace("\t", "    ").replace("\r", ""));
            if (n == line) {
                sb.setSpan(new BackgroundColorSpan(getColor(R.color.code_highlight)), start, sb.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new StyleSpan(Typeface.BOLD), start + number.length(), sb.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            if (n < to) sb.append('\n');
        }
        return sb;
    }

    private void copy(String text) {
        ClipboardManager cm = getSystemService(ClipboardManager.class);
        cm.setPrimaryClip(ClipData.newPlainText("Herald", text));
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Toast.makeText(this, R.string.copied, Toast.LENGTH_SHORT).show();
        }
    }

    // --- Menu ----------------------------------------------------------------

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.main, menu);
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        boolean done = session.phase == AnalysisSession.Phase.DONE && session.report != null;
        boolean busy = session.isBusy();
        menu.findItem(R.id.action_share).setVisible(done);
        menu.findItem(R.id.action_export).setVisible(done);
        menu.findItem(R.id.action_reanalyze).setVisible(
                !busy && prefs().getString(PREF_LAST_TREE, null) != null);
        menu.findItem(R.id.action_open_report).setVisible(!busy);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == android.R.id.home) {
            session.reset();
        } else if (id == R.id.action_reanalyze) {
            reanalyzeLast();
        } else if (id == R.id.action_share) {
            share();
        } else if (id == R.id.action_export) {
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("application/json");
            i.putExtra(Intent.EXTRA_TITLE, "herald-report.json");
            startForResult(i, REQ_EXPORT);
        } else if (id == R.id.action_open_report) {
            pickFile(REQ_REPORT, "application/json");
        } else if (id == R.id.action_termux) {
            startActivity(new Intent(this, TermuxActivity.class));
        } else if (id == R.id.action_about) {
            String engine;
            try {
                engine = HeraldNative.version();
            } catch (UnsatisfiedLinkError e) {
                engine = "?";
            }
            new AlertDialog.Builder(this)
                    .setTitle(R.string.app_name)
                    .setIcon(R.drawable.ic_emblem)
                    .setMessage(getString(R.string.about_text, BuildConfigHolder.versionName(this), engine))
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
        } else {
            return super.onOptionsItemSelected(item);
        }
        return true;
    }

    private void share() {
        Report r = session.report;
        if (r == null) return;
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_SUBJECT, getString(R.string.share_title) + " — " + r.label);
        send.putExtra(Intent.EXTRA_TEXT, r.toSummary());
        startActivity(Intent.createChooser(send, getString(R.string.share_title)));
    }

    private void exportTo(Uri uri) {
        Report r = session.report;
        if (r == null) return;
        try (OutputStream out = getContentResolver().openOutputStream(uri)) {
            if (out == null) throw new IOException(uri.toString());
            out.write(r.json.getBytes(StandardCharsets.UTF_8));
            Toast.makeText(this, R.string.exported, Toast.LENGTH_SHORT).show();
        } catch (IOException e) {
            Toast.makeText(this, getString(R.string.error_read, e.getMessage()), Toast.LENGTH_LONG).show();
        }
    }
}
