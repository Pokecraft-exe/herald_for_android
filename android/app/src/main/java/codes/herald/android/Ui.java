package codes.herald.android;

import android.content.Context;

/** Couleurs et libellés partagés par les écrans. */
final class Ui {
    private Ui() {}

    static int severityColor(Context c, String severity) {
        switch (severity) {
            case "error": return c.getColor(R.color.danger);
            case "warning": return c.getColor(R.color.warning);
            default: return c.getColor(R.color.info);
        }
    }

    static String severitySymbol(String severity) {
        switch (severity) {
            case "error": return "✕";
            case "warning": return "!";
            default: return "i";
        }
    }

    /** Gravité d'un relevé, au singulier. */
    static String severityName(Context c, String severity) {
        switch (severity) {
            case "error": return c.getString(R.string.severity_error_one);
            case "warning": return c.getString(R.string.severity_warning_one);
            default: return c.getString(R.string.severity_info_one);
        }
    }

    static int gradeColor(Context c, String grade) {
        if (grade.startsWith("A")) return c.getColor(R.color.success);
        if (grade.startsWith("B")) return 0xFF5E8F3A;
        if (grade.startsWith("C")) return c.getColor(R.color.warning);
        if (grade.startsWith("D")) return 0xFFD06A26;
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
}
