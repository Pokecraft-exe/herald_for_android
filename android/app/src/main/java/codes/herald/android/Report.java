package codes.herald.android;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Rapport d'analyse : {@code AnalyzeResponse} du moteur, lu depuis son JSON. */
public final class Report {

    public static final class Issue {
        public final String path;
        public final String rule;
        public final String category;
        public final String severity;
        public final String message;
        public final int line;
        public final int column;

        Issue(String path, JSONObject o) {
            this.path = path;
            this.rule = o.optString("rule");
            this.category = o.optString("category");
            this.severity = o.optString("severity", "info");
            this.message = o.optString("message");
            this.line = o.optInt("line");
            this.column = o.optInt("column");
        }

        int severityRank() {
            switch (severity) {
                case "error": return 0;
                case "warning": return 1;
                default: return 2;
            }
        }
    }

    /** Ce qui a été analysé (nom du dossier ou du fichier). */
    public String label = "";
    public final String json;
    public final List<Issue> issues;
    public final int fileCount;
    public final int score;
    public final String grade;
    public final int errors;
    public final int warnings;
    public final int infos;
    /** Préfixe retiré des chemins à l'affichage (analyse par chemin absolu). */
    public String rootPrefix = "";
    /** Code des fichiers ayant des relevés (vide pour un rapport importé). */
    public final Map<String, String> sources = new HashMap<>();

    private Report(String json, JSONObject o) {
        this.json = json;
        JSONArray files = o.optJSONArray("files");
        List<Issue> list = new ArrayList<>();
        int count = 0;
        if (files != null) {
            count = files.length();
            for (int i = 0; i < files.length(); i++) {
                JSONObject f = files.optJSONObject(i);
                if (f == null) continue;
                String path = f.optString("path");
                JSONArray issues = f.optJSONArray("issues");
                if (issues == null) continue;
                for (int j = 0; j < issues.length(); j++) {
                    JSONObject issue = issues.optJSONObject(j);
                    if (issue != null) list.add(new Issue(path, issue));
                }
            }
        }
        // Comme le CLI : par fichier, puis gravité, puis ligne.
        Collections.sort(list, (a, b) -> {
            int c = a.path.compareTo(b.path);
            if (c != 0) return c;
            c = Integer.compare(a.severityRank(), b.severityRank());
            if (c != 0) return c;
            return Integer.compare(a.line, b.line);
        });
        this.issues = Collections.unmodifiableList(list);
        this.fileCount = count;
        JSONObject s = o.optJSONObject("score");
        if (s == null) s = new JSONObject();
        this.score = s.optInt("value");
        this.grade = s.optString("grade", "?");
        this.errors = s.optInt("errors");
        this.warnings = s.optInt("warnings");
        this.infos = s.optInt("infos");
    }

    /**
     * Lit une réponse du moteur.
     *
     * @throws HeraldException si le moteur a renvoyé une erreur ou si le JSON
     *                         n'est pas un rapport Herald
     */
    public static Report parse(String json) throws HeraldException {
        JSONObject o;
        try {
            o = new JSONObject(json);
        } catch (JSONException e) {
            throw new HeraldException(e.getMessage(), true);
        }
        if (o.has("error")) {
            throw new HeraldException(o.optString("error"), false);
        }
        if (!o.has("score") || !o.has("files")) {
            throw new HeraldException("not a Herald report", true);
        }
        return new Report(json, o);
    }

    /** Chemin tel qu'affiché : relatif au dossier analysé. */
    public String displayPath(String path) {
        if (!rootPrefix.isEmpty() && path.startsWith(rootPrefix) && path.length() > rootPrefix.length()) {
            return path.substring(rootPrefix.length());
        }
        return path;
    }

    /** Forme d'une ligne de compilateur : {@code chemin:ligne:colonne message [règle]}. */
    public String locationLine(Issue i) {
        return displayPath(i.path) + ":" + i.line + ":" + i.column + " " + i.message + " [" + i.rule + "]";
    }

    public int totalIssues() {
        return issues.size();
    }

    /** Résumé texte, pour le partage. */
    public String toSummary() {
        StringBuilder sb = new StringBuilder();
        sb.append("Herald — ").append(label).append('\n');
        sb.append("Score ").append(score).append("/100 (").append(grade).append(")  ");
        sb.append(errors).append(" errors, ").append(warnings).append(" warnings, ")
                .append(infos).append(" infos\n\n");
        int shown = 0;
        for (Issue issue : issues) {
            if (shown++ == 200) {
                sb.append("…\n");
                break;
            }
            sb.append(issue.severity.isEmpty() ? '?' : Character.toUpperCase(issue.severity.charAt(0)))
                    .append(' ').append(locationLine(issue)).append('\n');
        }
        return sb.toString();
    }

    /** Erreur du moteur, ou JSON qui n'est pas un rapport. */
    public static final class HeraldException extends Exception {
        public final boolean notAReport;

        HeraldException(String message, boolean notAReport) {
            super(message);
            this.notAReport = notAReport;
        }
    }
}
