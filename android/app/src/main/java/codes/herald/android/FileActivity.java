package codes.herald.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;

/**
 * Fichier du projet : code numéroté, lignes à problème surlignées, et
 * modification (le fichier est réécrit, et renvoyé au dossier d'origine pour
 * une copie synchronisée).
 */
public final class FileActivity extends Activity {
    private static final String EXTRA_PATH = "path";
    private static final String EXTRA_FILE = "file";
    private static final String EXTRA_LINE = "line";
    private static final long MAX_SIZE = 2 * 1024 * 1024;

    private String project;
    private String relative;
    private int targetLine;
    private String content;
    private boolean editing;
    private boolean dirty;
    private LinearLayout root;
    private EditText editor;
    private final TreeMap<Integer, List<JSONObject>> issues = new TreeMap<>();

    static void open(Context c, String project, String relative, int line) {
        c.startActivity(new Intent(c, FileActivity.class)
                .putExtra(EXTRA_PATH, project).putExtra(EXTRA_FILE, relative).putExtra(EXTRA_LINE, line));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        project = getIntent().getStringExtra(EXTRA_PATH);
        relative = getIntent().getStringExtra(EXTRA_FILE);
        targetLine = getIntent().getIntExtra(EXTRA_LINE, 0);
        if (getActionBar() != null) getActionBar().setDisplayHomeAsUpEnabled(true);
        setTitle(new File(relative).getName());
        root = V.column(this);
        setContentView(root);
        collectIssues();
        Bg.run(this, () -> read(new File(project, relative)), text -> {
            content = text;
            render();
        }, e -> {
            TextView t = V.body(this, e.getMessage());
            t.setPadding(V.dp(this, 16), V.dp(this, 16), V.dp(this, 16), 0);
            root.addView(t);
        });
    }

    private void collectIssues() {
        JSONObject view = Session.view(project);
        JSONObject report = view != null ? view.optJSONObject("report") : null;
        JSONArray groups = report != null ? report.optJSONArray("groups") : null;
        for (int i = 0; groups != null && i < groups.length(); i++) {
            JSONObject g = groups.optJSONObject(i);
            if (g.optBoolean("resolved")) continue;
            JSONArray occ = g.optJSONArray("occurrences");
            for (int j = 0; occ != null && j < occ.length(); j++) {
                JSONObject o = occ.optJSONObject(j);
                if (!relative.equals(o.optString("file"))) continue;
                int line = o.has("line") && !o.isNull("line") ? o.optInt("line") : 0;
                try {
                    o.put("group", g.optInt("index"));
                } catch (org.json.JSONException ignored) {
                    // clé valide : n'arrive pas
                }
                issues.computeIfAbsent(line, k -> new ArrayList<>()).add(o);
            }
        }
    }

    private static String read(File f) throws Exception {
        if (f.length() > MAX_SIZE) throw new Exception("> 2 Mo");
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[32 * 1024];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return out.toString("UTF-8");
        }
    }

    private void render() {
        root.removeAllViews();
        invalidateOptionsMenu();
        TextView crumb = V.mono(this, relative, 12);
        crumb.setTextColor(getColor(R.color.ink_soft));
        crumb.setPadding(V.dp(this, 16), 0, V.dp(this, 16), V.dp(this, 6));
        root.addView(crumb);

        if (editing) {
            editor = new EditText(this);
            editor.setTypeface(android.graphics.Typeface.MONOSPACE);
            editor.setTextSize(13);
            editor.setGravity(Gravity.TOP | Gravity.START);
            editor.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            editor.setHorizontallyScrolling(true);
            editor.setBackgroundColor(getColor(R.color.code_bg));
            int p = V.dp(this, 12);
            editor.setPadding(p, p, p, p);
            editor.setText(content);
            editor.addTextChangedListener(new android.text.TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
                @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
                @Override public void afterTextChanged(android.text.Editable s) { dirty = true; }
            });
            root.addView(editor, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
            dirty = false;
            return;
        }

        // Problèmes du fichier, en tête.
        if (!issues.isEmpty()) {
            HorizontalScrollView hs = new HorizontalScrollView(this);
            hs.setHorizontalScrollBarEnabled(false);
            LinearLayout chips = V.row(this);
            chips.setPadding(V.dp(this, 16), 0, V.dp(this, 16), V.dp(this, 8));
            hs.addView(chips);
            for (java.util.Map.Entry<Integer, List<JSONObject>> e : issues.entrySet()) {
                JSONObject first = e.getValue().get(0);
                String label = (e.getKey() > 0 ? getString(R.string.line_short, e.getKey()) + " · " : "")
                        + first.optString("title");
                TextView chip = V.chip(this, Ui.severitySymbol(first.optString("severity")) + "  " + label, false);
                chip.setMaxWidth(V.dp(this, 260));
                chip.setSingleLine(true);
                chip.setEllipsize(android.text.TextUtils.TruncateAt.END);
                chip.setOnClickListener(v -> showIssues(e.getKey()));
                chips.addView(chip);
            }
            root.addView(hs);
        }

        String[] lines = content.split("\n", -1);
        int width = String.valueOf(lines.length).length();
        SpannableStringBuilder sb = new SpannableStringBuilder();
        int numberColor = getColor(R.color.code_line_number);
        for (int i = 0; i < lines.length; i++) {
            int n = i + 1;
            int start = sb.length();
            List<JSONObject> here = issues.get(n);
            // Marge en ASCII : même largeur que les chiffres en police à chasse fixe.
            String marker = here == null ? " " : gutter(worst(here));
            String num = String.format(Locale.ROOT, "%" + width + "d %s ", n, marker);
            sb.append(num);
            sb.setSpan(new ForegroundColorSpan(here == null ? numberColor
                    : Ui.severityColor(this, worst(here))), start, start + num.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.append(lines[i].replace("\t", "    "));
            if (here != null || n == targetLine) {
                sb.setSpan(new BackgroundColorSpan(getColor(R.color.code_highlight)), start, sb.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            if (i < lines.length - 1) sb.append('\n');
        }
        TextView code = V.mono(this, sb, 12);
        code.setTextIsSelectable(true);
        int p = V.dp(this, 12);
        code.setPadding(p, p, p, p * 3);
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.addView(code);
        ScrollView vs = new ScrollView(this);
        vs.setBackgroundColor(getColor(R.color.code_bg));
        vs.addView(hs);
        root.addView(vs, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        if (targetLine > 1) {
            code.post(() -> {
                Layout layout = code.getLayout();
                if (layout == null) return;
                int l = Math.min(targetLine - 1, layout.getLineCount() - 1);
                vs.scrollTo(0, Math.max(0, layout.getLineTop(l) - V.dp(this, 80)));
            });
        }
    }

    private static String gutter(String severity) {
        switch (severity) {
            case "critical": return "x";
            case "warning": return "!";
            default: return "i";
        }
    }

    private static String worst(List<JSONObject> list) {
        String w = "info";
        for (JSONObject o : list) {
            String s = o.optString("severity");
            if ("critical".equals(s)) return s;
            if ("warning".equals(s)) w = s;
        }
        return w;
    }

    private void showIssues(int line) {
        List<JSONObject> list = issues.get(line);
        if (list == null) return;
        LinearLayout col = V.column(this);
        int p = V.dp(this, 20);
        col.setPadding(p, V.dp(this, 8), p, 0);
        for (JSONObject o : list) {
            TextView title = V.heading(this, Ui.severitySymbol(o.optString("severity")) + "  " + o.optString("title"));
            title.setPadding(0, V.dp(this, 8), 0, 0);
            col.addView(title);
            String ex = o.optString("explanation", "");
            if (!ex.isEmpty() && !"null".equals(ex)) col.addView(V.body(this, ex));
            TextView more = V.text(this, getString(R.string.see_rule), 14, R.color.accent_text);
            more.setPadding(0, V.dp(this, 6), 0, V.dp(this, 6));
            V.clickable(more);
            more.setOnClickListener(v -> GroupActivity.open(this, project, o.optInt("group")));
            col.addView(more);
        }
        ScrollView s = new ScrollView(this);
        s.addView(col);
        new AlertDialog.Builder(this)
                .setTitle(line > 0 ? getString(R.string.line_short, line) : relative)
                .setView(s)
                .setPositiveButton(R.string.close, null)
                .show();
        targetLine = line;
    }

    // --- Modification --------------------------------------------------------

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        if (content == null) return true;
        if (editing) {
            menu.add(0, 2, 0, R.string.save).setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
            menu.add(0, 3, 0, android.R.string.cancel);
        } else {
            menu.add(0, 1, 0, R.string.edit).setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
        }
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        switch (item.getItemId()) {
            case android.R.id.home:
                onBackPressed();
                return true;
            case 1:
                editing = true;
                render();
                return true;
            case 2:
                save();
                return true;
            case 3:
                editing = false;
                render();
                return true;
            default:
                return super.onOptionsItemSelected(item);
        }
    }

    @Override
    public void onBackPressed() {
        if (editing && dirty) {
            new AlertDialog.Builder(this)
                    .setMessage(R.string.discard_changes)
                    .setPositiveButton(R.string.discard, (d, w) -> {
                        editing = false;
                        render();
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
            return;
        }
        if (editing) {
            editing = false;
            render();
            return;
        }
        super.onBackPressed();
    }

    private void save() {
        String text = editor.getText().toString();
        Bg.run(this, () -> {
            File f = new File(project, relative);
            try (FileOutputStream out = new FileOutputStream(f)) {
                out.write(text.getBytes(StandardCharsets.UTF_8));
            }
            if (Folders.isSynced(this, project)) Folders.writeBack(this, project, relative, text);
            return text;
        }, saved -> {
            content = saved;
            editing = false;
            dirty = false;
            render();
            Toast.makeText(this, R.string.saved_reanalyze, Toast.LENGTH_LONG).show();
        }, e -> Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show());
    }
}
