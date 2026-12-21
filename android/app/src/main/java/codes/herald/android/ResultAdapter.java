package codes.herald.android;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Liste des relevés, groupés par fichier (une ligne d'en-tête par fichier). */
final class ResultAdapter extends BaseAdapter {

    private static final int TYPE_FILE = 0;
    private static final int TYPE_ISSUE = 1;

    private static final class Row {
        final String path;
        final int count;
        final Report.Issue issue;

        Row(String path, int count) {
            this.path = path;
            this.count = count;
            this.issue = null;
        }

        Row(Report.Issue issue) {
            this.path = issue.path;
            this.count = 0;
            this.issue = issue;
        }
    }

    private final Context context;
    private final LayoutInflater inflater;
    private final List<Row> rows = new ArrayList<>();
    private Report report;

    ResultAdapter(Context context) {
        this.context = context;
        this.inflater = LayoutInflater.from(context);
    }

    /** Remplace le contenu ; {@code issues} est déjà trié par fichier. */
    void setIssues(Report report, List<Report.Issue> issues) {
        this.report = report;
        rows.clear();
        int i = 0;
        while (i < issues.size()) {
            String path = issues.get(i).path;
            int j = i;
            while (j < issues.size() && issues.get(j).path.equals(path)) j++;
            rows.add(new Row(path, j - i));
            for (int k = i; k < j; k++) rows.add(new Row(issues.get(k)));
            i = j;
        }
        notifyDataSetChanged();
    }

    @Override
    public int getCount() {
        return rows.size();
    }

    @Override
    public Report.Issue getItem(int position) {
        return rows.get(position).issue;
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public int getViewTypeCount() {
        return 2;
    }

    @Override
    public int getItemViewType(int position) {
        return rows.get(position).issue == null ? TYPE_FILE : TYPE_ISSUE;
    }

    @Override
    public boolean isEnabled(int position) {
        return rows.get(position).issue != null;
    }

    @Override
    public boolean areAllItemsEnabled() {
        return false;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        Row row = rows.get(position);
        if (row.issue == null) {
            View v = convertView != null ? convertView : inflater.inflate(R.layout.item_file, parent, false);
            ((TextView) v.findViewById(R.id.file_path)).setText(report != null ? report.displayPath(row.path) : row.path);
            ((TextView) v.findViewById(R.id.file_count)).setText(String.valueOf(row.count));
            return v;
        }
        View v = convertView != null ? convertView : inflater.inflate(R.layout.item_issue, parent, false);
        Report.Issue issue = row.issue;
        TextView badge = v.findViewById(R.id.severity);
        badge.setText(Ui.severitySymbol(issue.severity));
        badge.setBackgroundTintList(ColorStateList.valueOf(Ui.severityColor(context, issue.severity)));
        ((TextView) v.findViewById(R.id.message)).setText(issue.message);
        ((TextView) v.findViewById(R.id.meta)).setText(
                issue.line + ":" + issue.column + "  ·  " + issue.rule);
        v.setContentDescription(issue.severity + ", " + issue.message + ", line " + issue.line);
        return v;
    }
}
