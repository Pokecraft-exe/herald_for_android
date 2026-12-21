package codes.herald.android;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Lit les fichiers choisis par l'utilisateur via le Storage Access Framework
 * et construit la requête du moteur ({@code AnalyzeRequest}).
 *
 * <p>Mêmes règles que le CLI : dossiers cachés ignorés, entrées {@code ignore}
 * de {@code herald.config.json} respectées, contenu lu seulement pour les
 * fichiers que le moteur sait analyser (les autres restent dans la requête,
 * sans contenu, pour les règles sur les chemins comme {@code .env}).
 */
final class SourceCollector {

    /** Au-delà, un fichier n'est pas lu (fichier généré ou minifié, mémoire du téléphone). */
    static final long MAX_FILE_BYTES = 2L * 1024 * 1024;

    /**
     * Dossiers lourds ignorés si le projet n'a pas de {@code herald.config.json} :
     * sur un téléphone, parcourir {@code node_modules} coûte cher pour rien.
     */
    private static final List<String> DEFAULT_IGNORE =
            Arrays.asList("node_modules", "target", "build", "dist", "vendor", "__pycache__");

    interface Listener {
        void onFileFound(int count, String path);
    }

    static final class Collected {
        final JSONArray files = new JSONArray();
        final List<String> paths = new ArrayList<>();
        final List<String> codes = new ArrayList<>();
        String config;
        String label = "";

        int size() {
            return files.length();
        }

        String requestJson() {
            try {
                return new JSONObject().put("files", files).toString();
            } catch (JSONException e) {
                throw new IllegalStateException(e);
            }
        }

        void add(String path, String code) {
            try {
                files.put(new JSONObject().put("path", path).put("code", code));
            } catch (JSONException e) {
                throw new IllegalStateException(e);
            }
            paths.add(path);
            codes.add(code);
        }
    }

    private SourceCollector() {}

    /** Un dossier choisi avec {@code ACTION_OPEN_DOCUMENT_TREE}. */
    static Collected fromTree(ContentResolver cr, Uri tree, Listener listener, AtomicBoolean cancelled)
            throws IOException {
        Collected out = new Collected();
        String rootId = DocumentsContract.getTreeDocumentId(tree);
        Uri rootDoc = DocumentsContract.buildDocumentUriUsingTree(tree, rootId);
        out.label = queryName(cr, rootDoc, "folder");

        // Configuration du projet, à la racine.
        Set<String> ignore = new HashSet<>(DEFAULT_IGNORE);
        Entry configEntry = findChild(cr, tree, rootId, "herald.config.json");
        if (configEntry != null) {
            out.config = readText(cr, DocumentsContract.buildDocumentUriUsingTree(tree, configEntry.id));
            ignore = parseIgnore(out.config);
        }

        Deque<String[]> stack = new ArrayDeque<>(); // {documentId, cheminRelatif}
        stack.push(new String[] {rootId, ""});
        while (!stack.isEmpty()) {
            if (cancelled.get()) return out;
            String[] dir = stack.pop();
            for (Entry e : listChildren(cr, tree, dir[0])) {
                String rel = dir[1].isEmpty() ? e.name : dir[1] + "/" + e.name;
                if (e.isDir) {
                    if (e.name.startsWith(".") || ignore.contains(e.name)) continue;
                    stack.push(new String[] {e.id, rel});
                    continue;
                }
                String code = "";
                if (e.size <= MAX_FILE_BYTES && HeraldNative.isAnalyzable(rel)) {
                    try {
                        code = readText(cr, DocumentsContract.buildDocumentUriUsingTree(tree, e.id));
                    } catch (IOException ignored) {
                        // Fichier illisible : analysé comme vide (règles de chemin seulement).
                    }
                }
                out.add(rel, code);
                if (listener != null) listener.onFileFound(out.size(), rel);
            }
        }
        return out;
    }

    /** Un seul fichier (choisi, partagé vers l'app ou ouvert). */
    static Collected fromDocument(ContentResolver cr, Uri uri) throws IOException {
        Collected out = new Collected();
        String name = queryName(cr, uri, "file");
        out.label = name;
        out.add(name, readText(cr, uri));
        return out;
    }

    static String queryName(ContentResolver cr, Uri uri, String fallback) {
        if ("file".equals(uri.getScheme()) && uri.getLastPathSegment() != null) {
            return uri.getLastPathSegment();
        }
        try (Cursor c = cr.query(uri, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && !c.isNull(0)) return c.getString(0);
        } catch (RuntimeException ignored) {
            // Fournisseur qui ne connaît pas DISPLAY_NAME.
        }
        String last = uri.getLastPathSegment();
        return last != null ? last.substring(last.lastIndexOf('/') + 1) : fallback;
    }

    static String readText(ContentResolver cr, Uri uri) throws IOException {
        try (InputStream in = cr.openInputStream(uri)) {
            if (in == null) throw new IOException("cannot open " + uri);
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] chunk = new byte[16 * 1024];
            int n;
            long total = 0;
            while ((n = in.read(chunk)) != -1) {
                total += n;
                if (total > 16L * MAX_FILE_BYTES) throw new IOException("file too large");
                buf.write(chunk, 0, n);
            }
            return new String(buf.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static Set<String> parseIgnore(String config) {
        Set<String> out = new HashSet<>();
        try {
            JSONArray arr = new JSONObject(config).optJSONArray("ignore");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    String p = arr.optString(i).replaceAll("^/+|/+$", "");
                    if (!p.isEmpty()) out.add(p);
                }
            }
        } catch (JSONException e) {
            return new HashSet<>(DEFAULT_IGNORE);
        }
        return out;
    }

    private static final class Entry {
        String id;
        String name;
        boolean isDir;
        long size;
    }

    private static Entry findChild(ContentResolver cr, Uri tree, String parentId, String name) {
        for (Entry e : listChildren(cr, tree, parentId)) {
            if (!e.isDir && e.name.equals(name)) return e;
        }
        return null;
    }

    private static List<Entry> listChildren(ContentResolver cr, Uri tree, String parentId) {
        List<Entry> out = new ArrayList<>();
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId);
        String[] cols = {
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
        };
        try (Cursor c = cr.query(children, cols, null, null, null)) {
            if (c == null) return out;
            while (c.moveToNext()) {
                Entry e = new Entry();
                e.id = c.getString(0);
                e.name = c.isNull(1) ? "" : c.getString(1);
                e.isDir = DocumentsContract.Document.MIME_TYPE_DIR.equals(c.getString(2));
                e.size = c.isNull(3) ? 0 : c.getLong(3);
                if (e.id != null && !e.name.isEmpty()) out.add(e);
            }
        }
        return out;
    }
}
