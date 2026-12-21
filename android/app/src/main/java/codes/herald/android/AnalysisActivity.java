package codes.herald.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.File;
import java.util.HashSet;
import java.util.Set;

/**
 * Analyse en cours : synchronisation de la copie (si le dossier en est une),
 * puis analyse par le moteur de l'app de bureau, avec son pourcentage et
 * son étape. Quitter l'écran n'arrête pas l'analyse : son résultat est
 * enregistré dans l'historique.
 */
public final class AnalysisActivity extends Activity {
    private static final String EXTRA_PATH = "path";
    /** Analyses en cours (une par projet). */
    private static final Set<String> RUNNING = new HashSet<>();

    private String path;
    private TextView percent;
    private TextView message;
    private ProgressBar bar;
    private boolean finished;

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            if (finished) return;
            JSONObject p = Herald.progress();
            if (p.has("percent")) show(p.optInt("percent"), p.optString("message"));
            Bg.mainDelayed(this, 200);
        }
    };

    static void start(Context c, String path) {
        c.startActivity(new Intent(c, AnalysisActivity.class).putExtra(EXTRA_PATH, path));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        path = getIntent().getStringExtra(EXTRA_PATH);
        setTitle(new File(path).getName());

        LinearLayout box = V.column(this);
        box.setGravity(Gravity.CENTER);
        int p = V.dp(this, 32);
        box.setPadding(p, p, p, p);
        ImageView emblem = new ImageView(this);
        emblem.setImageResource(R.drawable.ic_emblem);
        box.addView(emblem, new LinearLayout.LayoutParams(V.dp(this, 112), V.dp(this, 112)));
        TextView title = V.title(this, getString(R.string.analyzing_named, new File(path).getName()));
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, V.dp(this, 16), 0, 0);
        box.addView(title);
        percent = V.text(this, "0 %", 40, R.color.ink);
        percent.setGravity(Gravity.CENTER);
        percent.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        box.addView(percent);
        bar = V.bar(this, 0, 100, getColor(R.color.accent));
        LinearLayout.LayoutParams lp = V.matchWidth();
        lp.topMargin = V.dp(this, 16);
        box.addView(bar, lp);
        message = V.body(this, "");
        message.setGravity(Gravity.CENTER);
        message.setSingleLine(true);
        message.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        message.setPadding(0, V.dp(this, 12), 0, 0);
        box.addView(message, V.matchWidth());
        TextView note = V.text(this, getString(R.string.analysis_background_note), 12, R.color.ink_soft);
        note.setGravity(Gravity.CENTER);
        note.setPadding(0, V.dp(this, 32), 0, 0);
        box.addView(note);
        setContentView(box);
        run();
    }

    private void show(int value, String text) {
        percent.setText(getString(R.string.percent, value));
        bar.setProgress(value);
        message.setText(text);
    }

    private void run() {
        synchronized (RUNNING) {
            if (RUNNING.contains(path)) {
                // Déjà lancée (rotation, second appui) : on suit la même.
                Bg.main(poll);
                waitForOther();
                return;
            }
            RUNNING.add(path);
        }
        boolean synced = Folders.isSynced(this, path);
        if (synced) show(0, getString(R.string.syncing));
        Bg.main(poll);
        Bg.run(this, () -> {
            try {
                Herald.init(this);
                if (synced) {
                    Folders.sync(this, path, (count, file) -> Bg.main(() ->
                            message.setText(getString(R.string.syncing_file, count, file))));
                }
                return Herald.analyze(path);
            } finally {
                synchronized (RUNNING) {
                    RUNNING.remove(path);
                }
            }
        }, report -> done(), e -> fail(e.getMessage()));
    }

    /** Attend la fin d'une analyse lancée par une autre instance de l'écran. */
    private void waitForOther() {
        Bg.mainDelayed(() -> {
            boolean running;
            synchronized (RUNNING) {
                running = RUNNING.contains(path);
            }
            if (isFinishing()) return;
            if (running) waitForOther();
            else done();
        }, 300);
    }

    private void done() {
        finished = true;
        Bg.cancel(poll);
        ProjectActivity.open(this, path);
        finish();
    }

    private void fail(String error) {
        finished = true;
        Bg.cancel(poll);
        new AlertDialog.Builder(this)
                .setTitle(R.string.error_title)
                .setMessage(error)
                .setPositiveButton(android.R.string.ok, (d, w) -> finish())
                .setOnCancelListener(d -> finish())
                .show();
    }

    @Override
    protected void onDestroy() {
        finished = true;
        Bg.cancel(poll);
        super.onDestroy();
    }
}
