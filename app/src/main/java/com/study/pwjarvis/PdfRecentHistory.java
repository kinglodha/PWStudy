package com.study.pwjarvis;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Log;
import java.util.*;

/** Device-local history shared by the reader, home and PDF library. */
public final class PdfRecentHistory {
    private PdfRecentHistory() {}
    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("pdf_manager", Context.MODE_PRIVATE);
    }

    /** Ignore malformed historical entries without discarding the saved history. */
    public static List<String> ids(Context c) {
        Map<String, ?> saved;
        try {
            saved = prefs(c).getAll();
        } catch (RuntimeException error) {
            Log.w("TweakRecentPdf", "Could not read PDF history", error);
            return new ArrayList<>();
        }
        List<String> ids = new ArrayList<>();
        Object recent = saved.get("recent");
        if (recent instanceof Set<?>) {
            for (Object value : (Set<?>) recent) {
                if (!(value instanceof String)) continue;
                String id = (String) value;
                if (id.isEmpty()) continue;
                try {
                    if (id.startsWith("/") || "content".equals(Uri.parse(id).getScheme())) ids.add(id);
                } catch (RuntimeException error) {
                    Log.w("TweakRecentPdf", "Skipping malformed PDF identifier", error);
                }
            }
        }
        // Sort from a single preferences snapshot: avoid repeated disk-backed lookups
        // for each comparator invocation when a large PDF library is opened.
        ids.sort((a, b) -> {
            long ta = timestamp(saved.get("recent:" + a));
            long tb = timestamp(saved.get("recent:" + b));
            int order = Long.compare(tb, ta);
            return order != 0 ? order : a.compareTo(b);
        });
        return ids;
    }

    private static long timestamp(Object value) {
        return value instanceof Number ? ((Number) value).longValue() : 0L;
    }

    public static long time(Context c, String id) {
        if (id == null) return 0L;
        try { return timestamp(prefs(c).getAll().get("recent:" + id)); }
        catch (RuntimeException error) { return 0L; }
    }

    public static String name(Context c, String id) {
        if (id == null || id.isEmpty()) return "PDF";
        try {
            Object value = prefs(c).getAll().get("recent_name:" + id);
            if (value instanceof String && !((String) value).isEmpty()) return (String) value;
            String part = Uri.parse(id).getLastPathSegment();
            if (part == null || part.isEmpty()) return "PDF";
            return part.substring(part.lastIndexOf('/') + 1);
        } catch (RuntimeException error) {
            Log.w("TweakRecentPdf", "Could not read PDF display name", error);
            return "PDF";
        }
    }

    public static void record(Context c, String id, String name) {
        if (id == null || id.isEmpty()) return;
        SharedPreferences p = prefs(c);
        Set<String> ids = new HashSet<>(ids(c));
        ids.add(id);
        p.edit().putStringSet("recent", ids)
            .putString("recent_name:" + id, name)
            .putLong("recent:" + id, System.currentTimeMillis()).apply();
    }

    public static void rename(Context c, String oldId, String newId, String name) {
        if (oldId == null || newId == null || oldId.isEmpty() || newId.isEmpty()) return;
        SharedPreferences p = prefs(c);
        Set<String> ids = new HashSet<>(ids(c));
        if (!ids.remove(oldId) && !ids.contains(newId)) return;
        ids.add(newId);
        long last = Math.max(time(c, oldId), time(c, newId));
        p.edit().remove("recent_name:" + oldId).remove("recent:" + oldId)
            .putStringSet("recent", ids).putString("recent_name:" + newId, name)
            .putLong("recent:" + newId, last).apply();
    }
}
