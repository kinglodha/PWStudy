package com.study.pwjarvis;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import java.util.ArrayDeque;

/** Read all child metadata with one query per granted directory. */
final class GrantedPdfScanner {
    private static final String[] COLUMNS = {
        Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
        Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED
    };

    static PdfIndex scan(ContentResolver resolver, Uri root, String name,
                         boolean hidden, PdfIndex.Listener listener) {
        PdfIndex index = new PdfIndex(root.toString(), name);
        ArrayDeque<Uri> pending = new ArrayDeque<>();
        pending.add(root);
        while (!pending.isEmpty() && !listener.cancelled()) {
            if (index.full()) { index.incomplete = true; break; }
            Uri folder = pending.removeFirst();
            index.visitedFolders++;
            String parent = folder.toString();
            Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(root,
                    DocumentsContract.getDocumentId(folder));
            try (Cursor rows = resolver.query(children, COLUMNS, null, null, null)) {
                if (rows == null) { index.incomplete = true; continue; }
                while (!listener.cancelled() && rows.moveToNext()) {
                    if (index.full()) { index.incomplete = true; break; }
                    String id = rows.getString(0), label = rows.getString(1), mime = rows.getString(2);
                    if (id == null || label == null || (!hidden && label.startsWith("."))) continue;
                    boolean directory = Document.MIME_TYPE_DIR.equals(mime);
                    if (!directory && !PdfIndex.pdf(label) && !"application/pdf".equals(mime)) continue;
                    Uri child = DocumentsContract.buildDocumentUriUsingTree(root, id);
                    boolean added = index.add(new PdfIndex.Item(child.toString(), label, parent,
                            directory, rows.isNull(3) ? -1 : rows.getLong(3), rows.getLong(4)));
                    if (added && directory) pending.addLast(child);
                    if (added && !directory && index.fileCount % 48 == 0) index.publishIfReady(listener);
                }
                Bundle extras = rows.getExtras();
                if (extras != null && extras.getBoolean(DocumentsContract.EXTRA_LOADING)) index.incomplete = true;
            } catch (RuntimeException unavailable) { index.incomplete = true; }
            index.publishIfReady(listener);
        }
        return index;
    }
}
