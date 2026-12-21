package codes.herald.android;

/**
 * Enveloppe Java de l'analyse de Herald Desktop, écrite en Rust
 * ({@code crates/herald-jni}, au-dessus de la bibliothèque {@code herald_desktop}).
 *
 * <p>Toutes les fonctions renvoient du JSON ; une erreur est renvoyée sous la
 * forme {@code {"error": "..."}}. Préférer {@link Herald}, qui lit ce JSON et
 * lève une exception en cas d'erreur. Les appels peuvent bloquer (analyse,
 * réseau, base) : à faire hors du fil UI.
 */
final class HeraldNative {
    static {
        System.loadLibrary("herald_jni");
    }

    private HeraldNative() {}

    static native String init(String dataDir);
    static native String version();

    static native String projects();
    static native String addProject(String path);
    static native String removeProject(String path);

    static native String analyze(String path);
    static native String progress();

    static native String projectView(String path);
    static native String toggleResolved(String path, int group);

    static native String dependencies(String path);
    static native String recheckCve(String path);
    static native String alerts();
    static native String markAlertRead(String osvId, String projectPath);
    static native String markAllAlertsRead();

    static native String rules();
    static native String ruleSource(String id);
    static native String setRuleEnabled(String id, boolean enabled);
    static native String resetRules();
    static native String checkRule(String source, String own);
    static native String saveCustomRule(String own, String source);
    static native String deleteCustomRule(String id);
    static native String setCustomRuleEnabled(String id, boolean enabled);

    static native String projectSettings(String path);
    static native String saveProjectSettings(String path, String json);

    static native String export(String path, String format, String outPath);
}
