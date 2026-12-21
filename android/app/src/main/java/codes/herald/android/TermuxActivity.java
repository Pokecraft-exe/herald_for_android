package codes.herald.android;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

/** Mode d'emploi du CLI {@code herald} dans Termux, commandes prêtes à copier. */
public final class TermuxActivity extends Activity {

    static final String TERMUX_PACKAGE = "com.termux";
    static final String REPO_URL = "https://github.com/pokecraft-exe/herald_for_android";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_termux);
        if (getActionBar() != null) getActionBar().setDisplayHomeAsUpEnabled(true);

        ViewGroup steps = findViewById(R.id.termux_steps);
        addStep(steps, R.string.termux_step_install,
                "pkg install -y git\n"
                        + "git clone " + REPO_URL + " ~/herald\n"
                        + "sh ~/herald/android/termux/install.sh",
                R.string.termux_step_install_note);
        addStep(steps, R.string.termux_step_run,
                "cd ~/my-project\n"
                        + "herald .\n"
                        + "herald src/ --json > report.json",
                0);
        addStep(steps, R.string.termux_step_open, "herald . --open", R.string.termux_step_open_note);
        addStep(steps, R.string.termux_step_path,
                "am start -a " + MainActivity.ACTION_ANALYZE_PATH + " \\\n"
                        + "  -e path \"$(realpath ~/storage/shared/my-project)\"",
                R.string.termux_step_path_note);

        Button open = findViewById(R.id.open_termux);
        Intent launch = getPackageManager().getLaunchIntentForPackage(TERMUX_PACKAGE);
        open.setOnClickListener(v -> {
            if (launch != null) {
                startActivity(launch);
            } else {
                Toast.makeText(this, R.string.termux_missing, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void addStep(ViewGroup parent, int title, String command, int note) {
        View v = LayoutInflater.from(this).inflate(R.layout.item_command, parent, false);
        ((TextView) v.findViewById(R.id.command_title)).setText(title);
        ((TextView) v.findViewById(R.id.command_text)).setText(command);
        if (note != 0) {
            TextView n = v.findViewById(R.id.command_note);
            n.setText(note);
            n.setVisibility(View.VISIBLE);
        }
        v.findViewById(R.id.command_copy).setOnClickListener(b -> {
            ClipboardManager cm = getSystemService(ClipboardManager.class);
            cm.setPrimaryClip(ClipData.newPlainText("herald", command));
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                Toast.makeText(this, R.string.copied, Toast.LENGTH_SHORT).show();
            }
        });
        // Avant le bouton « Ouvrir Termux », dernier enfant.
        parent.addView(v, parent.getChildCount() - 1);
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
