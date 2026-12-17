package com.study.pwjarvis;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.util.LruCache;
import android.widget.ImageView;
import java.io.File;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Shared memory-only first pages. Neither the cache nor queued work keeps an Activity alive. */
final class PdfCovers {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService WORKERS = Executors.newFixedThreadPool(2);
    private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>(8 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap bitmap) { return bitmap.getByteCount(); }
    };
    private static final Map<String, List<WeakReference<ImageView>>> WAITING = new HashMap<>();

    static Uri uri(String id) {
        return id.startsWith("/") ? Uri.fromFile(new File(id)) : Uri.parse(id);
    }

    static ParcelFileDescriptor open(Context context, String id) throws IOException {
        Uri uri = uri(id);
        if ("file".equalsIgnoreCase(uri.getScheme()))
            return ParcelFileDescriptor.open(new File(uri.getPath()), ParcelFileDescriptor.MODE_READ_ONLY);
        if (!"content".equalsIgnoreCase(uri.getScheme())) throw new IOException("Unsupported PDF");
        ParcelFileDescriptor descriptor = context.getContentResolver().openFileDescriptor(uri, "r");
        if (descriptor == null) throw new IOException("Document unavailable");
        return descriptor;
    }

    static void bind(ImageView view, String id, long modified, long bytes) {
        if (id == null) return;
        String key = modified + ":" + bytes + ":" + id;
        view.setTag(key);
        Bitmap cached = CACHE.get(key);
        if (cached != null) { view.setImageBitmap(cached); return; }
        List<WeakReference<ImageView>> targets = WAITING.get(key);
        if (targets != null) { targets.add(new WeakReference<>(view)); return; }
        targets = new ArrayList<>();
        targets.add(new WeakReference<>(view));
        WAITING.put(key, targets);
        Context app = view.getContext().getApplicationContext();
        WORKERS.execute(() -> {
            Bitmap result = render(app, id);
            MAIN.post(() -> {
                List<WeakReference<ImageView>> waiting = WAITING.remove(key);
                if (result == null || waiting == null) return;
                CACHE.put(key, result);
                for (WeakReference<ImageView> ref : waiting) {
                    ImageView target = ref.get();
                    if (target != null && key.equals(target.getTag())) target.setImageBitmap(result);
                }
            });
        });
    }

    private static Bitmap render(Context app, String id) {
        try (ParcelFileDescriptor fd = open(app, id); PdfRenderer renderer = new PdfRenderer(fd)) {
            if (renderer.getPageCount() == 0) return null;
            try (PdfRenderer.Page page = renderer.openPage(0)) {
                int w = page.getWidth(), h = page.getHeight();
                if (w <= 0 || h <= 0) return null;
                float scale = Math.min(300f / w, 400f / h);
                Bitmap cover = Bitmap.createBitmap(Math.max(1, Math.round(w * scale)),
                        Math.max(1, Math.round(h * scale)), Bitmap.Config.ARGB_8888);
                cover.eraseColor(Color.WHITE);
                page.render(cover, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                return cover;
            }
        } catch (Exception | OutOfMemoryError unavailable) {
            // Locked, missing, and non-seekable files keep their placeholder.
            return null;
        }
    }
}
