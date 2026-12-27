package id.tabdock.docklauncher;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.provider.DocumentsContract;

import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/** Reads and optimally decodes images from a SAF folder. */
public final class PhotoStore {

    private static final int MAX_IMAGES = 600;
    private static final int MAX_DEPTH = 3;

    private static final String[] COLUMNS = new String[]{
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_MIME_TYPE
    };

    private PhotoStore() {}

    public static List<Uri> listImages(Context context, Uri treeUri) {
        List<Uri> images = new ArrayList<>();
        if (treeUri == null) return images;

        ContentResolver resolver = context.getContentResolver();
        ArrayDeque<Node> queue = new ArrayDeque<>();
        String rootId;
        try {
            rootId = DocumentsContract.getTreeDocumentId(treeUri);
        } catch (Exception e) {
            return images;
        }
        queue.add(new Node(DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, rootId), 0));

        while (!queue.isEmpty() && images.size() < MAX_IMAGES) {
            Node node = queue.poll();
            Cursor cursor = null;
            try {
                cursor = resolver.query(node.uri, COLUMNS, null, null, null);
                if (cursor == null) continue;
                while (cursor.moveToNext() && images.size() < MAX_IMAGES) {
                    String id = cursor.getString(0);
                    String mime = cursor.getString(1);
                    if (id == null || mime == null) continue;
                    if (mime.startsWith("image/")) {
                        images.add(DocumentsContract.buildDocumentUriUsingTree(treeUri, id));
                    } else if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime) && node.depth + 1 < MAX_DEPTH) {
                        queue.add(new Node(DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, id), node.depth + 1));
                    }
                }
            } catch (Exception ignored) {
            } finally {
                if (cursor != null) cursor.close();
            }
        }
        return images;
    }

    /** Decodes a bitmap downsampled to fit the target container dimensions cleanly. */
    public static Bitmap decodeOptimal(Context context, Uri uri, int reqWidth, int reqHeight) {
        ContentResolver resolver = context.getContentResolver();
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        InputStream in = null;
        try {
            in = resolver.openInputStream(uri);
            BitmapFactory.decodeStream(in, null, bounds);
        } catch (Exception e) {
            return null;
        } finally {
            closeQuietly(in);
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;

        int maxReq = Math.max(256, Math.max(reqWidth, reqHeight));
        int sample = 1;
        while (Math.max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxReq) {
            sample *= 2;
        }

        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        opts.inPreferredConfig = Bitmap.Config.RGB_565; // 50% less RAM on 2GB tablet
        try {
            in = resolver.openInputStream(uri);
            return BitmapFactory.decodeStream(in, null, opts);
        } catch (Exception e) {
            return null;
        } finally {
            closeQuietly(in);
        }
    }

    private static void closeQuietly(InputStream in) {
        if (in != null) {
            try { in.close(); } catch (Exception ignored) {}
        }
    }

    private static final class Node {
        final Uri uri;
        final int depth;
        Node(Uri uri, int depth) { this.uri = uri; this.depth = depth; }
    }
}
