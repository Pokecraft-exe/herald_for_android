package codes.herald.android;

import android.content.Context;
import android.content.pm.PackageManager;

/** Version de l'app, lue depuis le paquet (sans dépendre de BuildConfig). */
final class BuildConfigHolder {
    private BuildConfigHolder() {}

    static String versionName(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return "?";
        }
    }
}
