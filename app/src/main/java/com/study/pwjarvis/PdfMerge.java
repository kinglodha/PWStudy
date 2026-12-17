package com.study.pwjarvis;

import android.content.Context;
import android.net.Uri;
import android.provider.DocumentsContract;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.io.MemoryUsageSetting;
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import java.io.*;
import java.util.*;

/** Build and validate a private result before writing to a new, empty user-picked document. */
final class PdfMerge {
    static String identity(Uri uri) {
        if ("content".equals(uri.getScheme())) {
            try {
                String id = DocumentsContract.getDocumentId(uri);
                if ("com.android.externalstorage.documents".equals(uri.getAuthority())
                        && id.startsWith("primary:"))
                    return new File(android.os.Environment.getExternalStorageDirectory(), id.substring(8)).getPath();
                return uri.getAuthority() + "/" + id;
            } catch (RuntimeException ignored) { }
        }
        return "file".equals(uri.getScheme()) ? uri.getPath() : uri.toString();
    }

    static void write(Context app, List<PdfIndex.Item> files, Uri destination) throws IOException {
        if (!"content".equals(destination.getScheme())) throw new IOException("Choose a new PDF file");
        Set<String> ids = new HashSet<>();
        String outputId = identity(destination);
        for (PdfIndex.Item item : files) {
            String key = identity(PdfCovers.uri(item.id));
            if (item.directory || key == null || key.equals(outputId))
                throw new IOException("Choose a different output file");
            if (!ids.add(key)) throw new IOException("Duplicate source: " + item.name);
        }
        if (ids.size() < 2) throw new IOException("Select at least two PDFs");
        PDFBoxResourceLoader.init(app);
        File result = File.createTempFile("merge-", ".pdf", app.getCacheDir());
        try {
            PDFMergerUtility merger = new PDFMergerUtility();
            MemoryUsageSetting memory = MemoryUsageSetting.setupTempFileOnly().setTempDir(app.getCacheDir());
            int pages = 0;
            try (PDDocument combined = new PDDocument(memory)) {
                for (PdfIndex.Item item : files) {
                    // Close each source before opening the next, including large folder selections.
                    try (InputStream input = app.getContentResolver().openInputStream(PdfCovers.uri(item.id))) {
                        if (input == null) throw new IOException("Cannot read source");
                        try (PDDocument source = PDDocument.load(input, memory)) {
                            if (source.getNumberOfPages() < 1) throw new IOException("Empty document");
                            pages += source.getNumberOfPages();
                            merger.appendDocument(combined, source);
                        }
                    } catch (IOException | RuntimeException e) {
                        throw new IOException("Cannot merge " + item.name + ". Check access, password and storage.", e);
                    }
                }
                if (combined.getNumberOfPages() != pages) throw new IOException("Page count mismatch");
                combined.save(result);
            }
            try (PDDocument check = PDDocument.load(result, memory)) {
                if (check.getNumberOfPages() != pages) throw new IOException("Incomplete PDF");
            }
            try (InputStream existing = app.getContentResolver().openInputStream(destination)) {
                if (existing == null || existing.read() != -1) throw new IOException("Select a new empty file");
            }
            try (InputStream input = new FileInputStream(result);
                 OutputStream output = app.getContentResolver().openOutputStream(destination, "w")) {
                if (output == null) throw new IOException("Cannot write to that folder");
                byte[] buffer = new byte[65536];
                int n;
                while ((n = input.read(buffer)) != -1) output.write(buffer, 0, n);
            }
        } finally {
            if (!result.delete()) android.util.Log.w("TweakMerge", "Temporary PDF cleanup deferred");
        }
    }
}
