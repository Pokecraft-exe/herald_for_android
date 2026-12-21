package codes.herald.android;

import android.content.Context;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;

/**
 * Accès typé au moteur : appelle {@link HeraldNative}, lit le JSON et lève
 * {@link HeraldException} en cas d'erreur. À appeler hors du fil UI.
 */
final class Herald {
    private static volatile boolean initialized;

    private Herald() {}

    /** Dossier des données de l'app (base SQLite, cache OSV) : stockage privé. */
    static synchronized void init(Context c) {
        if (initialized) return;
        File dir = new File(c.getFilesDir(), "herald");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        HeraldNative.init(dir.getAbsolutePath());
        initialized = true;
    }

    static JSONObject parse(String json) throws HeraldException {
        Object value;
        try {
            value = new org.json.JSONTokener(json).nextValue();
        } catch (JSONException e) {
            throw new HeraldException(e.getMessage());
        }
        if (value instanceof JSONObject) {
            JSONObject o = (JSONObject) value;
            if (o.has("error")) throw new HeraldException(o.optString("error"));
            return o;
        }
        // Valeur simple (version) : enveloppée.
        try {
            return new JSONObject().put("value", value);
        } catch (JSONException e) {
            throw new HeraldException(e.getMessage());
        }
    }

    static String version() {
        try {
            return parse(HeraldNative.version()).optString("value", "?");
        } catch (HeraldException | UnsatisfiedLinkError e) {
            return "?";
        }
    }

    static JSONObject projects() throws HeraldException { return parse(HeraldNative.projects()); }
    static JSONObject addProject(String path) throws HeraldException { return parse(HeraldNative.addProject(path)); }
    static void removeProject(String path) throws HeraldException { parse(HeraldNative.removeProject(path)); }
    static JSONObject analyze(String path) throws HeraldException { return parse(HeraldNative.analyze(path)); }

    static JSONObject progress() {
        try {
            return parse(HeraldNative.progress());
        } catch (HeraldException e) {
            return new JSONObject();
        }
    }

    static JSONObject projectView(String path) throws HeraldException { return parse(HeraldNative.projectView(path)); }
    static JSONObject toggleResolved(String path, int group) throws HeraldException {
        return parse(HeraldNative.toggleResolved(path, group));
    }
    static JSONObject dependencies(String path) throws HeraldException { return parse(HeraldNative.dependencies(path)); }
    static JSONObject recheckCve(String path) throws HeraldException { return parse(HeraldNative.recheckCve(path)); }
    static JSONObject alerts() throws HeraldException { return parse(HeraldNative.alerts()); }
    static void markAlertRead(String osvId, String project) throws HeraldException {
        parse(HeraldNative.markAlertRead(osvId, project));
    }
    static void markAllAlertsRead() throws HeraldException { parse(HeraldNative.markAllAlertsRead()); }
    static JSONObject rules() throws HeraldException { return parse(HeraldNative.rules()); }
    static JSONObject ruleSource(String id) throws HeraldException { return parse(HeraldNative.ruleSource(id)); }
    static void setRuleEnabled(String id, boolean enabled) throws HeraldException {
        parse(HeraldNative.setRuleEnabled(id, enabled));
    }
    static void resetRules() throws HeraldException { parse(HeraldNative.resetRules()); }
    static JSONObject checkRule(String source, String own) throws HeraldException {
        return parse(HeraldNative.checkRule(source, own));
    }
    static JSONObject saveCustomRule(String own, String source) throws HeraldException {
        return parse(HeraldNative.saveCustomRule(own, source));
    }
    static void deleteCustomRule(String id) throws HeraldException { parse(HeraldNative.deleteCustomRule(id)); }
    static void setCustomRuleEnabled(String id, boolean enabled) throws HeraldException {
        parse(HeraldNative.setCustomRuleEnabled(id, enabled));
    }
    static JSONObject projectSettings(String path) throws HeraldException {
        return parse(HeraldNative.projectSettings(path));
    }
    static void saveProjectSettings(String path, String json) throws HeraldException {
        parse(HeraldNative.saveProjectSettings(path, json));
    }
    static JSONObject export(String path, String format, String out) throws HeraldException {
        return parse(HeraldNative.export(path, format, out));
    }

    static final class HeraldException extends Exception {
        HeraldException(String message) {
            super(message);
        }
    }
}
