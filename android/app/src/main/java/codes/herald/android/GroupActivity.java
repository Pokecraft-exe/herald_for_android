package codes.herald.android;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.MenuItem;
import android.widget.ScrollView;

import org.json.JSONObject;

/** Détail d'un groupe de problèmes en plein écran (téléphone). */
public final class GroupActivity extends Activity {
    private static final String EXTRA_PATH = "path";
    private static final String EXTRA_GROUP = "group";

    private String path;
    private int index;
    private ScrollView scroll;

    static void open(Context c, String path, int group) {
        c.startActivity(new Intent(c, GroupActivity.class)
                .putExtra(EXTRA_PATH, path).putExtra(EXTRA_GROUP, group));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        path = getIntent().getStringExtra(EXTRA_PATH);
        index = getIntent().getIntExtra(EXTRA_GROUP, 0);
        if (getActionBar() != null) getActionBar().setDisplayHomeAsUpEnabled(true);
        scroll = new ScrollView(this);
        setContentView(scroll);
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
    }

    private void render() {
        JSONObject g = Session.group(path, index);
        if (g == null) {
            finish();
            return;
        }
        setTitle(Ui.categoryLabel(this, g.optString("category")));
        android.view.View content = GroupPane.build(this, path, g, v -> render());
        int p = V.dp(this, 16);
        content.setPadding(p, p / 2, p, p * 2);
        int y = scroll.getScrollY();
        scroll.removeAllViews();
        scroll.addView(V.centered(this, content, 760));
        scroll.post(() -> scroll.scrollTo(0, y));
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }
}
