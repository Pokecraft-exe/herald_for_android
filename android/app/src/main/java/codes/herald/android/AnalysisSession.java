package codes.herald.android;

import android.content.ContentResolver;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.IOException;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * État de l'analyse, partagé par l'app : survit aux rotations d'écran et à la
 * recréation de l'activité, qui s'y abonne dans {@code onStart}.
 *
 * <p>Une seule analyse à la fois, sur un fil dédié ; le moteur natif ne doit
 * jamais tourner sur le fil UI.
 */
final class AnalysisSession {

    enum Phase { IDLE, SCANNING, ANALYZING, DONE, FAILED }

    interface Listener {
        void onSessionChanged(AnalysisSession session);
    }

    private static final AnalysisSession INSTANCE = new AnalysisSession();

    static AnalysisSession get() {
        return INSTANCE;
    }

    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "herald-analysis");
        // Le moteur parallélise lui-même ; ce fil ne fait qu'attendre.
        t.setPriority(Thread.NORM_PRIORITY - 1);
        return t;
    });
    private final Handler main = new Handler(Looper.getMainLooper());
    private Listener listener;
    private AtomicBoolean cancelled = new AtomicBoolean();
    private int generation;

    Phase phase = Phase.IDLE;
    /** Fichiers trouvés (lecture) ou à analyser (analyse). */
    int total;
    /** Fichiers analysés, pendant l'analyse. */
    int done;
    String currentPath = "";
    Report report;
    String error;
    /** L'erreur vient d'un JSON qui n'est pas un rapport. */
    boolean errorNotAReport;
    /** Chemin refusé faute d'accès au stockage. */
    String deniedPath;

    private final Runnable progressPoll = new Runnable() {
        @Override
        public void run() {
            if (phase != Phase.ANALYZING) return;
            done = Math.min(HeraldNative.progress(), total);
            notifyListener();
            main.postDelayed(this, 150);
        }
    };

    void setListener(Listener l) {
        listener = l;
        if (l != null) l.onSessionChanged(this);
    }

    boolean isBusy() {
        return phase == Phase.SCANNING || phase == Phase.ANALYZING;
    }

    /** Abandonne l'analyse en cours : son résultat sera ignoré. */
    void cancel() {
        cancelled.set(true);
        generation++;
        main.removeCallbacks(progressPoll);
        phase = report != null ? Phase.DONE : Phase.IDLE;
        notifyListener();
    }

    /** Revient à l'accueil. */
    void reset() {
        if (isBusy()) cancel();
        report = null;
        error = null;
        deniedPath = null;
        phase = Phase.IDLE;
        notifyListener();
    }

    void analyzeTree(ContentResolver cr, Uri tree) {
        start(flag -> SourceCollector.fromTree(cr, tree, (count, path) -> {
            // Une mise à jour toutes les 16 entrées : la file du fil UI reste légère.
            if (!flag.get() && (count < 16 || count % 16 == 0)) {
                post(() -> {
                    if (flag.get()) return;
                    total = count;
                    currentPath = path;
                    notifyListener();
                });
            }
        }, flag));
    }

    void analyzeDocument(ContentResolver cr, Uri uri) {
        start(flag -> SourceCollector.fromDocument(cr, uri));
    }

    /** Analyse par chemin (stockage partagé), à la façon du CLI. */
    void analyzePath(String path) {
        File f = new File(path);
        begin(Phase.ANALYZING);
        total = 0;
        int gen = generation;
        worker.execute(() -> {
            if (!f.canRead()) {
                post(gen, () -> {
                    deniedPath = path;
                    fail(path, false);
                });
                return;
            }
            int count = countFiles(f);
            post(gen, () -> {
                total = count;
                main.post(progressPoll);
            });
            String root = f.getAbsolutePath();
            String json = HeraldNative.analyzePath(root);
            String prefix = (f.isFile() ? f.getParent() : root) + "/";
            finish(gen, json, f.getName(), null, prefix);
        });
    }

    /** Ouvre un rapport JSON (produit par {@code herald --json} ou {@code --open}). */
    void openReport(ContentResolver cr, Uri uri) {
        begin(Phase.SCANNING);
        int gen = generation;
        worker.execute(() -> {
            try {
                String json = SourceCollector.readText(cr, uri);
                Report r = Report.parse(json);
                r.label = SourceCollector.queryName(cr, uri, "report.json");
                post(gen, () -> succeed(r));
            } catch (Report.HeraldException e) {
                if (e.notAReport) {
                    // Un .json qui n'est pas un rapport : on l'analyse comme du code.
                    post(gen, () -> analyzeDocument(cr, uri));
                } else {
                    post(gen, () -> fail(e.getMessage(), false));
                }
            } catch (IOException e) {
                post(gen, () -> fail(e.getMessage(), false));
            }
        });
    }

    private interface Collect {
        SourceCollector.Collected run(AtomicBoolean cancelled) throws IOException;
    }

    private void start(Collect collect) {
        begin(Phase.SCANNING);
        int gen = generation;
        AtomicBoolean flag = cancelled;
        worker.execute(() -> {
            SourceCollector.Collected c;
            try {
                c = collect.run(flag);
            } catch (IOException | RuntimeException e) {
                post(gen, () -> fail(e.getMessage(), false));
                return;
            }
            if (flag.get()) return;
            if (c.size() == 0) {
                post(gen, () -> fail(null, false));
                return;
            }
            post(gen, () -> {
                phase = Phase.ANALYZING;
                total = c.size();
                done = 0;
                notifyListener();
                main.post(progressPoll);
            });
            String json = HeraldNative.analyze(c.requestJson(), c.config);
            finish(gen, json, c.label, c, null);
        });
    }

    private void finish(int gen, String json, String label, SourceCollector.Collected sources,
            String diskPrefix) {
        try {
            Report r = Report.parse(json);
            r.label = label;
            if (diskPrefix != null) {
                // Analyse par chemin : le code des fichiers à relevés est relu sur le disque.
                r.rootPrefix = diskPrefix;
                for (Report.Issue i : r.issues) {
                    if (r.sources.containsKey(i.path)) continue;
                    File file = new File(i.path);
                    if (file.isFile() && file.length() <= SourceCollector.MAX_FILE_BYTES) {
                        try {
                            r.sources.put(i.path, readFile(file));
                        } catch (IOException | RuntimeException ignored) {
                            // Illisible : le détail s'affichera sans extrait.
                        }
                    }
                }
            }
            if (sources != null) {
                // On ne garde en mémoire que le code des fichiers à relevés.
                Set<String> withIssues = new HashSet<>();
                for (Report.Issue i : r.issues) withIssues.add(i.path);
                for (int i = 0; i < sources.paths.size(); i++) {
                    String p = sources.paths.get(i);
                    if (withIssues.contains(p)) r.sources.put(p, sources.codes.get(i));
                }
            }
            post(gen, () -> succeed(r));
        } catch (Report.HeraldException e) {
            post(gen, () -> fail(e.getMessage(), e.notAReport));
        }
    }

    private void begin(Phase p) {
        cancelled.set(true);
        cancelled = new AtomicBoolean();
        generation++;
        main.removeCallbacks(progressPoll);
        phase = p;
        total = 0;
        done = 0;
        currentPath = "";
        error = null;
        errorNotAReport = false;
        deniedPath = null;
        notifyListener();
    }

    private void succeed(Report r) {
        main.removeCallbacks(progressPoll);
        report = r;
        phase = Phase.DONE;
        notifyListener();
    }

    private void fail(String message, boolean notAReport) {
        main.removeCallbacks(progressPoll);
        error = message;
        errorNotAReport = notAReport;
        phase = Phase.FAILED;
        notifyListener();
    }

    private void post(Runnable r) {
        main.post(r);
    }

    /** N'exécute {@code r} que si l'analyse {@code gen} est toujours la courante. */
    private void post(int gen, Runnable r) {
        main.post(() -> {
            if (gen == generation) r.run();
        });
    }

    private void notifyListener() {
        if (listener != null) listener.onSessionChanged(this);
    }

    private static String readFile(File f) throws IOException {
        try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
            java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
            byte[] chunk = new byte[16 * 1024];
            int n;
            while ((n = in.read(chunk)) != -1) buf.write(chunk, 0, n);
            return new String(buf.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    private static int countFiles(File f) {
        if (f.isFile()) return 1;
        File[] children = f.listFiles();
        if (children == null) return 0;
        int n = 0;
        for (File c : children) {
            if (c.isDirectory()) {
                if (!c.getName().startsWith(".")) n += countFiles(c);
            } else {
                n++;
            }
        }
        return n;
    }
}
