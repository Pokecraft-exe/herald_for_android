package codes.herald.android;

import android.Manifest;
import android.app.Activity;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.Settings;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Dossiers des projets. L'analyse (code de l'app de bureau) lit de vrais
 * chemins :
 * <ul>
 *   <li>un dossier du stockage partagé est analysé sur place (accès à tous
 *       les fichiers requis) ;</li>
 *   <li>un dossier d'un autre fournisseur (Termux, cloud…) est copié dans le
 *       stockage de l'app et resynchronisé avant chaque analyse ; les
 *       modifications de l'éditeur y sont réécrites.</li>
 * </ul>
 */
final class Folders {
    private static final String PREFS = "synced_projects";

    /** Dossiers jamais copiés : générés ou dépendances, que l'analyse ignore aussi. */
    private static final Set<String> SKIP = new HashSet<>(Arrays.asList(
            "node_modules", "target", "build", "dist", "vendor", "out", "obj", ".git",
            "__pycache__", ".gradle", ".idea", ".vscode", ".next", "coverage", ".cache",
            "venv", ".venv", "Pods", "DerivedData"));

    /** Au-delà, un fichier n'est pas copié (l'analyse s'arrête à 500 Ko). */
    private static final long MAX_FILE = 1024 * 1024;

    interface Progress {
        void onFile(int count, String path);
    }

    private Folders() {}

    // --- Accès au stockage ---------------------------------------------------

    static boolean hasAllFilesAccess(Context c) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return Environment.isExternalStorageManager();
        }
        return c.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED
                && c.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED;
    }

    static void requestAllFilesAccess(Activity a, int requestCode) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                a.startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:" + a.getPackageName())));
            } catch (RuntimeException e) {
                a.startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
            }
        } else {
            a.requestPermissions(new String[] {
                Manifest.permission.READ_EXTERNAL_STORAGE,
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
            }, requestCode);
        }
    }

    // --- Dossier choisi → chemin ------------------------------------------------

    /**
     * Chemin réel d'un dossier choisi avec {@code ACTION_OPEN_DOCUMENT_TREE},
     * s'il est sur un volume de stockage ; {@code null} sinon (Termux, cloud…).
     */
    static String pathOf(Uri tree) {
        if (!"com.android.externalstorage.documents".equals(tree.getAuthority())) return null;
        String id = DocumentsContract.getTreeDocumentId(tree);
        int colon = id.indexOf(':');
        if (colon < 0) return null;
        String volume = id.substring(0, colon);
        String rel = id.substring(colon + 1);
        File root;
        if ("primary".equalsIgnoreCase(volume)) {
            root = Environment.getExternalStorageDirectory();
        } else if ("home".equalsIgnoreCase(volume)) {
            root = new File(Environment.getExternalStorageDirectory(), "Documents");
        } else {
            root = new File("/storage/" + volume);
        }
        return rel.isEmpty() ? root.getAbsolutePath() : new File(root, rel).getAbsolutePath();
    }

    // --- Copies synchronisées ------------------------------------------------

    static boolean isSynced(Context c, String path) {
        return prefs(c).contains(path);
    }

    static Uri treeOf(Context c, String path) {
        String uri = prefs(c).getString(path, null);
        return uri == null ? null : Uri.parse(uri);
    }

    /** Dossier local de la copie d'un dossier choisi ; l'enregistre. */
    static String registerSynced(Context c, Uri tree) {
        String name = displayName(c.getContentResolver(), tree);
        String safe = name.replaceAll("[^A-Za-z0-9._-]", "_");
        File dir = new File(new File(c.getFilesDir(), "projects"), safe);
        // Deux dossiers du même nom : suffixe.
        int n = 2;
        while (dir.exists() && !tree.toString().equals(prefs(c).getString(dir.getAbsolutePath(), ""))) {
            dir = new File(new File(c.getFilesDir(), "projects"), safe + "-" + n++);
        }
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        prefs(c).edit().putString(dir.getAbsolutePath(), tree.toString()).apply();
        return dir.getAbsolutePath();
    }

    static void forget(Context c, String path) {
        if (!isSynced(c, path)) return;
        prefs(c).edit().remove(path).apply();
        deleteTree(new File(path));
    }

    /** Recopie le dossier d'origine dans sa copie locale (fichiers changés seulement). */
    static void sync(Context c, String path, Progress progress) throws IOException {
        Uri tree = treeOf(c, path);
        if (tree == null) return;
        ContentResolver cr = c.getContentResolver();
        File root = new File(path);
        Set<String> seen = new HashSet<>();
        int[] count = {0};
        String rootId = DocumentsContract.getTreeDocumentId(tree);
        try {
            copyDir(cr, tree, rootId, root, "", seen, count, progress);
        } catch (SecurityException e) {
            throw new IOException(c.getString(R.string.error_sync_permission), e);
        }
        pruneMissing(root, "", seen);
    }

    /** Réécrit un fichier modifié dans le dossier d'origine. */
    static void writeBack(Context c, String projectPath, String relative, String text) throws IOException {
        Uri tree = treeOf(c, projectPath);
        if (tree == null) return;
        ContentResolver cr = c.getContentResolver();
        String docId = DocumentsContract.getTreeDocumentId(tree);
        for (String part : relative.split("/")) {
            docId = childId(cr, tree, docId, part);
            if (docId == null) throw new IOException(relative);
        }
        Uri doc = DocumentsContract.buildDocumentUriUsingTree(tree, docId);
        try (OutputStream out = cr.openOutputStream(doc, "wt")) {
            if (out == null) throw new IOException(relative);
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static void copyDir(ContentResolver cr, Uri tree, String dirId, File target, String rel,
            Set<String> seen, int[] count, Progress progress) throws IOException {
        //noinspection ResultOfMethodCallIgnored
        target.mkdirs();
        for (Entry e : children(cr, tree, dirId)) {
            String childRel = rel.isEmpty() ? e.name : rel + "/" + e.name;
            File out = new File(target, e.name);
            if (e.dir) {
                if (SKIP.contains(e.name)) continue;
                seen.add(childRel);
                copyDir(cr, tree, e.id, out, childRel, seen, count, progress);
                continue;
            }
            if (e.size > MAX_FILE) continue;
            seen.add(childRel);
            count[0]++;
            if (progress != null && (count[0] < 20 || count[0] % 20 == 0)) progress.onFile(count[0], childRel);
            if (out.isFile() && out.length() == e.size && out.lastModified() >= e.modified && e.modified > 0) {
                continue;
            }
            try (InputStream in = cr.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, e.id));
                 OutputStream os = new FileOutputStream(out)) {
                if (in == null) continue;
                byte[] buf = new byte[32 * 1024];
                int n;
                while ((n = in.read(buf)) != -1) os.write(buf, 0, n);
            }
            if (e.modified > 0) //noinspection ResultOfMethodCallIgnored
                out.setLastModified(e.modified);
        }
    }

    private static void pruneMissing(File dir, String rel, Set<String> seen) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            String childRel = rel.isEmpty() ? f.getName() : rel + "/" + f.getName();
            if (!seen.contains(childRel)) {
                deleteTree(f);
            } else if (f.isDirectory()) {
                pruneMissing(f, childRel, seen);
            }
        }
    }

    static void deleteTree(File f) {
        File[] children = f.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    static String displayName(ContentResolver cr, Uri tree) {
        Uri doc = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
        try (Cursor cursor = cr.query(doc, new String[] {DocumentsContract.Document.COLUMN_DISPLAY_NAME},
                null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) return cursor.getString(0);
        } catch (RuntimeException ignored) {
            // Fournisseur sans nom affichable : repli sur l'identifiant.
        }
        String id = DocumentsContract.getTreeDocumentId(tree);
        return id.substring(id.lastIndexOf('/') + 1).replace(':', '_');
    }

    private static final class Entry {
        String id;
        String name;
        boolean dir;
        long size;
        long modified;
    }

    private static String childId(ContentResolver cr, Uri tree, String parent, String name) {
        for (Entry e : children(cr, tree, parent)) if (e.name.equals(name)) return e.id;
        return null;
    }

    private static List<Entry> children(ContentResolver cr, Uri tree, String parent) {
        List<Entry> out = new ArrayList<>();
        Uri uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent);
        String[] cols = {
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        };
        try (Cursor cursor = cr.query(uri, cols, null, null, null)) {
            if (cursor == null) return out;
            while (cursor.moveToNext()) {
                Entry e = new Entry();
                e.id = cursor.getString(0);
                e.name = cursor.isNull(1) ? "" : cursor.getString(1);
                e.dir = DocumentsContract.Document.MIME_TYPE_DIR.equals(cursor.getString(2));
                e.size = cursor.isNull(3) ? 0 : cursor.getLong(3);
                e.modified = cursor.isNull(4) ? 0 : cursor.getLong(4);
                if (e.id != null && !e.name.isEmpty() && !e.name.contains("/")) out.add(e);
            }
        }
        return out;
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
