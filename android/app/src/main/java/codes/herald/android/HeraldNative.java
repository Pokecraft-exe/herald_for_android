package codes.herald.android;

/**
 * Enveloppe Java du moteur Herald, écrit en Rust ({@code crates/herald-jni}).
 *
 * <p>Toutes les données passent en JSON : la requête est un {@code AnalyzeRequest}
 * ({@code {"files": [{"path": ..., "code": ...}]}}) et la réponse un
 * {@code AnalyzeResponse}, identique à la sortie de {@code herald --json}. Une
 * erreur du moteur est renvoyée sous la forme {@code {"error": "..."}}.
 *
 * <p>Les analyses sont bloquantes et peuvent durer : à appeler hors du fil UI.
 */
public final class HeraldNative {
    static {
        System.loadLibrary("herald_jni");
    }

    private HeraldNative() {}

    /** Version du moteur. */
    public static native String version();

    /** Vrai si le moteur sait analyser ce chemin (langage ou manifeste reconnu). */
    public static native boolean isAnalyzable(String path);

    /** Fichiers déjà analysés pendant l'analyse en cours. */
    public static native int progress();

    /**
     * Analyse des fichiers fournis en mémoire.
     *
     * @param requestJson {@code AnalyzeRequest} en JSON
     * @param configJson  contenu de {@code herald.config.json}, ou {@code null}
     */
    public static native String analyze(String requestJson, String configJson);

    /** Analyse un fichier ou un dossier par son chemin (comme le CLI). */
    public static native String analyzePath(String path);
}
