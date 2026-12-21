package codes.herald.android;

import android.content.Context;

/** Couleurs et libellés partagés (mêmes paliers et catégories que l'app de bureau). */
final class Ui {
    private Ui() {}

    static int severityColor(Context c, String severity) {
        switch (severity) {
            case "critical": case "error": return c.getColor(R.color.danger);
            case "warning": return c.getColor(R.color.warning);
            default: return c.getColor(R.color.info);
        }
    }

    static String severitySymbol(String severity) {
        switch (severity) {
            case "critical": case "error": return "✕";
            case "warning": return "!";
            default: return "i";
        }
    }

    static String severityLabel(Context c, String severity) {
        switch (severity) {
            case "critical": case "error": return c.getString(R.string.severity_critical);
            case "warning": return c.getString(R.string.severity_warning);
            default: return c.getString(R.string.severity_info);
        }
    }

    static int gradeColor(Context c, String grade) {
        if (grade == null || grade.isEmpty()) return c.getColor(R.color.ink_soft);
        switch (grade.charAt(0)) {
            case 'A': return c.getColor(R.color.success);
            case 'B': return 0xFF5E8F3A;
            case 'C': return c.getColor(R.color.warning);
            case 'D': return 0xFFD06A26;
            default: return c.getColor(R.color.danger);
        }
    }

    static int scoreColor(Context c, int score) {
        if (score >= 90) return c.getColor(R.color.success);
        if (score >= 75) return 0xFF5E8F3A;
        if (score >= 60) return c.getColor(R.color.warning);
        if (score >= 40) return 0xFFD06A26;
        return c.getColor(R.color.danger);
    }

    static String categoryLabel(Context c, String category) {
        switch (category) {
            case "security": return c.getString(R.string.category_security);
            case "quality": return c.getString(R.string.category_quality);
            case "dependencies": return c.getString(R.string.category_dependencies);
            case "git": return c.getString(R.string.category_git);
            case "pattern": return c.getString(R.string.category_pattern);
            case "tests": case "testing": return c.getString(R.string.category_tests);
            case "devops": return c.getString(R.string.category_devops);
            default: return category;
        }
    }

    static final String[] CATEGORIES = {
        "security", "quality", "git", "devops", "pattern", "dependencies", "tests",
    };
}
