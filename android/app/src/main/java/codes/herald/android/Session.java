package codes.herald.android;

import org.json.JSONObject;

import java.util.HashMap;
import java.util.Map;

/** Dernière vue chargée de chaque projet, partagée entre ses écrans. */
final class Session {
    private static final Map<String, JSONObject> VIEWS = new HashMap<>();

    private Session() {}

    static synchronized JSONObject view(String path) {
        return VIEWS.get(path);
    }

    static synchronized void put(String path, JSONObject view) {
        VIEWS.put(path, view);
    }

    /** Groupe de problèmes {@code index} du rapport du projet. */
    static synchronized JSONObject group(String path, int index) {
        JSONObject view = VIEWS.get(path);
        if (view == null) return null;
        JSONObject report = view.optJSONObject("report");
        if (report == null) return null;
        org.json.JSONArray groups = report.optJSONArray("groups");
        if (groups == null) return null;
        for (int i = 0; i < groups.length(); i++) {
            JSONObject g = groups.optJSONObject(i);
            if (g != null && g.optInt("index", -1) == index) return g;
        }
        return null;
    }
}
