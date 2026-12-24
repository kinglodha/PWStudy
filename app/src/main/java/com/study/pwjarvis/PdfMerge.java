package com.study.pwjarvis;

import android.content.Context;
import android.net.Uri;
import android.os.Environment;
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
        if (uri == null) return null;
        if ("content".equals(uri.getScheme())) {
            try {
                String id = DocumentsContract.getDocumentId(uri);
                if (id == null || id.isEmpty() || uri.getAuthority() == null) return null;
                if ("com.android.externalstorage.documents".equals(uri.getAuthority())
                        && id.startsWith("primary:")) {
                    // Normalize provider IDs to the same canonical identity used by file://
                    // references. A raw path containing dot segments must not bypass
                    // source/destination alias checks.
                    return new File(Environment.getExternalStorageDirectory(), id.substring(8))
                            .getCanonicalPath();
                }
                return uri.getAuthority() + "/" + id;
            } catch (IOException | RuntimeException unavailable) {
                // Keep opaque providers (including FileProvider) usable as stable URI identities.
                // The primary external-storage provider is special: if its path cannot be
                // canonicalized, do not substitute a URI string for a filesystem identity.
                return "com.android.externalstorage.documents".equals(uri.getAuthority())
                        ? null : uri.toString();
            }
        }
        if ("file".equals(uri.getScheme())) {
            try {
                String path = uri.getPath();
                return path == null || path.isEmpty() ? null : new File(path).getCanonicalPath();
            } catch (IOException | RuntimeException unavailable) {
                return null;
            }
        }
        return uri.toString();
    }

    static void write(Context app, List<PdfIndex.Item> files, Uri destination) throws IOException {
        if (destination == null || !"content".equals(destination.getScheme()))
            throw new IOException("Choose a new PDF file");
        if (files == null || files.size() < 2) throw new IOException("Select at least two PDFs");
        Set<String> ids = new HashSet<>();
        String outputId = identity(destination);
        if (outputId == null) throw new IOException("Cannot verify output document identity");
        for (PdfIndex.Item item : files) {
            if (item == null) throw new IOException("Choose valid PDF files");
            String key = identity(PdfCovers.uri(item.id));
            if (item.directory || key == null || key.equals(outputId))
                throw new IOException("Choose a different output file");
            if (!ids.add(key)) throw new IOException("Duplicate source: " + item.name);
        }
        if (ids.size() < 2) throw new IOException("Select at least two PDFs");
        long bytes = 0;
        for (PdfIndex.Item item : files) {
            long size = size(app, item.id, item.size);
            if (size > Long.MAX_VALUE - bytes) throw new IOException("Selection too large");
            bytes += size;
        }
        checkSpace(app, bytes);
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
            publish(app, result, destination);
        } finally {
            result.delete();
        }
    }

    static long size(Context app, String id, long known) {
        if (known > 0) return known;
        try (android.os.ParcelFileDescriptor fd = PdfCovers.open(app, id)) {
            return Math.max(0, fd.getStatSize());
        } catch (Exception unavailable) { return 0; }
    }

    static void checkSpace(Context app, long bytes) throws IOException {
        if (app.getCacheDir().getUsableSpace() < PdfPagePlan.requiredSpace(bytes))
            throw new IOException("Free more storage before creating this copy");
    }

    static void publish(Context app, File result, Uri destination) throws IOException {
        if (result == null || destination == null || !"content".equals(destination.getScheme())
                || !result.isFile() || result.length() == 0)
            throw new IOException("Choose a new document");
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
        try (InputStream copy = app.getContentResolver().openInputStream(destination);
             InputStream source = new FileInputStream(result)) {
            if (copy == null || !Arrays.equals(digest(source, result.length()), digest(copy, result.length())))
                throw new IOException("The saved copy could not be verified");
        }
    }

    private static byte[] digest(InputStream stream, long length) throws IOException {
        java.security.MessageDigest hash;
        try { hash = java.security.MessageDigest.getInstance("SHA-256"); }
        catch (java.security.NoSuchAlgorithmException impossible) { throw new IOException(impossible); }
        byte[] buffer = new byte[65536];
        for (int n; (n = stream.read(buffer)) != -1;) {
            if (n < 1 || n > length) throw new IOException("Unexpected copy length");
            length -= n;
            hash.update(buffer, 0, n);
        }
        if (length != 0) throw new IOException("Incomplete copy");
        return hash.digest();
    }
}
