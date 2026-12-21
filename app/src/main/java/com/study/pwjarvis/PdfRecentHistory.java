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

    /** Accept device-local paths and document URIs, never arbitrary URL schemes. */
    private static boolean validId(String id) {
        if (id == null || id.isEmpty()) return false;
        // Reject malformed identifiers before handing them to a document provider.
        // NUL/control characters can make file and URI operations fail later.
        for (int i = 0; i < id.length(); i++) {
            char ch = id.charAt(i);
            if (ch < 0x20 || ch == 0x7f) return false;
        }
        // Double-leading slashes are ambiguous with authority-style paths.
        if (id.startsWith("//")) return false;
        try {
            // Encoded control bytes are just as unsafe as literal controls when
            // a provider decodes the URI before opening a document.
            String decoded = id;
            // Providers may decode percent escapes more than once. Reject nested
            // encoded controls before persisting history. Bound decoding to avoid
            // untrusted, deeply nested identifiers.
            for (int depth = 0; depth < 4; depth++) {
                String next = Uri.decode(decoded);
                for (int i = 0; i < next.length(); i++) {
                    char ch = next.charAt(i);
                    if (ch < 0x20 || ch == 0x7f) return false;
                }
                if (next.equals(decoded)) break;
                decoded = next;
            }
            // Refuse identifiers that still contain another decoding layer.
            if (!Uri.decode(decoded).equals(decoded)) return false;
            if (decoded.startsWith("//")) return false;
            // Apply decoded-character checks to absolute local paths too.
            if (id.startsWith("/")) return id.length() > 1 && !decoded.endsWith("/");
            Uri uri = Uri.parse(id);
            String scheme = uri.getScheme();
            if ("content".equalsIgnoreCase(scheme)) {
                // A bare provider authority is not a PDF document identifier.
                String path = uri.getPath();
                if (uri.getAuthority() == null || uri.getAuthority().isEmpty()
                        || path == null || path.isEmpty()) return false;
                // getPath() decodes one layer and excludes query/fragment text.
                // Inspect only the path so a query ending in '/' cannot change
                // document classification, while encoded path separators cannot
                // disguise a directory as a document.
                for (int depth = 1; depth < 4 && path.indexOf('%') >= 0; depth++) {
                    path = Uri.decode(path);
                }
                return path.startsWith("/") && path.length() > 1
                    && !path.startsWith("//") && !path.endsWith("/");
            }
            if ("file".equalsIgnoreCase(scheme)) {
                // Local file history must never accept remote or relative paths.
                String authority = uri.getAuthority();
                String path = uri.getPath();
                if ((authority != null && !authority.isEmpty()) || path == null) return false;
                for (int depth = 1; depth < 4 && path.indexOf('%') >= 0; depth++) {
                    path = Uri.decode(path);
                }
                return path.startsWith("/") && path.length() > 1
                    && !path.startsWith("//") && !path.endsWith("/");
            }
            return false;
        } catch (RuntimeException error) {
            return false;
        }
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
        Set<String> uniqueIds = new LinkedHashSet<>();
        Object recent = saved.get("recent");
        Object recovered = saved.get("recent_recovery");
        for (Object source : new Object[]{recent, recovered}) {
            if (!(source instanceof Set<?>)) continue;
            try {
                for (Object value : (Set<?>) source) {
                    if (!(value instanceof String)) continue;
                    String id = (String) value;
                    if (validId(id)) uniqueIds.add(id);
                }
            } catch (RuntimeException error) {
                Log.w("TweakRecentPdf", "Skipping unreadable PDF history entries", error);
            }
        }
        List<String> ids = new ArrayList<>(uniqueIds);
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
            Object value = prefs(c).getString("recent_name:" + id, null);
            if (value instanceof String && !((String) value).isEmpty()) return (String) value;
            String part = Uri.parse(id).getLastPathSegment();
            if (part == null || part.isEmpty()) return "PDF";
            return part.substring(part.lastIndexOf('/') + 1);
        } catch (RuntimeException error) {
            Log.w("TweakRecentPdf", "Could not read PDF display name", error);
            return "PDF";
        }
    }

    // Serialize in-process history updates so concurrent opens and rename callbacks
    // cannot both read the same old set and overwrite one another's additions.
    public static synchronized void record(Context c, String id, String name) {
        if (!validId(id)) return;
        try {
            SharedPreferences p = prefs(c);
            Map<String, ?> snapshot = p.getAll();
            Object raw = snapshot.get("recent");
            boolean recover = raw != null && !(raw instanceof Set<?>);
            if (raw instanceof Set<?>) {
                for (Object entry : (Set<?>) raw) {
                    if (!(entry instanceof String)) {
                        recover = true;
                        break;
                    }
                }
            }
            Object recoveryValue = snapshot.get("recent_recovery");
            if (!recover && (raw == null || (raw instanceof Set<?> && !((Set<?>) raw).contains(id)))
                    && recoveryValue instanceof Set<?> && ((Set<?>) recoveryValue).contains(id)) {
                recover = true;
            }
            String key = recover ? "recent_recovery" : "recent";
            Object storedValue = snapshot.get(key);
            if (storedValue != null && !(storedValue instanceof Set<?>)) {
                Log.w("TweakRecentPdf", "History set has an incompatible type: " + key);
                return;
            }
            Set<String> ids = new HashSet<>();
            if (storedValue instanceof Set<?>) {
                for (Object entry : (Set<?>) storedValue) {
                    if (!(entry instanceof String)) {
                        Log.w("TweakRecentPdf", "History contains a non-string entry");
                        return;
                    }
                    ids.add((String) entry);
                }
            }
            ids.add(id);
            SharedPreferences.Editor edit = p.edit().putStringSet(key, ids)
                .putLong("recent:" + id, System.currentTimeMillis());
            if (name != null && !name.trim().isEmpty()) {
                edit.putString("recent_name:" + id, name);
            }
            edit.apply();
        } catch (RuntimeException error) {
            Log.w("TweakRecentPdf", "Could not record PDF history", error);
        }
    }

    /** Remove only this document from a well-formed history set. Never delete the file. */
    static synchronized void forget(Context c, String id) {
        if (!validId(id)) return;
        try {
            SharedPreferences p = prefs(c);
            Map<String, ?> snapshot = p.getAll();
            SharedPreferences.Editor edit = p.edit();
            for (String key : new String[]{"recent", "recent_recovery"}) {
                Object raw = snapshot.get(key);
                if (!(raw instanceof Set<?>) || !((Set<?>) raw).contains(id)) continue;
                Set<String> kept = new HashSet<>();
                for (Object value : (Set<?>) raw) {
                    if (!(value instanceof String)) return;
                    if (!id.equals(value)) kept.add((String) value);
                }
                edit.putStringSet(key, kept);
            }
            edit.remove("recent:" + id).remove("recent_name:" + id).apply();
        } catch (RuntimeException error) {
            Log.w("TweakRecentPdf", "Could not remove history item", error);
        }
    }

    public static synchronized void rename(Context c, String oldId, String newId, String name) {
        if (!validId(oldId) || !validId(newId)) return;
        try {
            SharedPreferences p = prefs(c);
            Map<String, ?> snapshot = p.getAll();
            Object raw = snapshot.get("recent");
            Object recoveryValue = snapshot.get("recent_recovery");
            boolean recover = raw != null && !(raw instanceof Set<?>);
            if (!recover && (raw == null || (raw instanceof Set<?> && !((Set<?>) raw).contains(oldId)))
                    && recoveryValue instanceof Set<?> && ((Set<?>) recoveryValue).contains(oldId)) {
                recover = true;
            }
            String key = recover ? "recent_recovery" : "recent";
            Object storedValue = snapshot.get(key);
            if (storedValue != null && !(storedValue instanceof Set<?>)) {
                Log.w("TweakRecentPdf", "Cannot rename malformed history set: " + key);
                return;
            }
            Set<String> ids = new HashSet<>();
            if (storedValue instanceof Set<?>) {
                for (Object entry : (Set<?>) storedValue) {
                    if (!(entry instanceof String)) {
                        Log.w("TweakRecentPdf", "Cannot rename history with non-string entries");
                        return;
                    }
                    ids.add((String) entry);
                }
            }
            Set<?> recoveryIds = recoveryValue instanceof Set<?> ? (Set<?>) recoveryValue
                : Collections.emptySet();
            if (oldId.equals(newId)) {
                if (!ids.contains(oldId)) return;
                if (name != null && !name.trim().isEmpty()) {
                    p.edit().putString("recent_name:" + oldId, name).apply();
                }
                return;
            }
            if (!ids.contains(oldId)) return;
            Object normalValue = snapshot.get("recent");
            if (ids.contains(newId)
                || (normalValue instanceof Set<?> && ((Set<?>) normalValue).contains(newId))
                || recoveryIds.contains(newId)) return;
            Set<String> recoveredAfterRename = null;
            Set<String> normalAfterRename = null;
            if (!recover && recoveryIds.contains(oldId)) {
                recoveredAfterRename = new HashSet<>();
                for (Object entry : recoveryIds) {
                    if (!(entry instanceof String)) {
                        Log.w("TweakRecentPdf", "Cannot rename mixed-type recovery history");
                        return;
                    }
                    recoveredAfterRename.add((String) entry);
                }
                recoveredAfterRename.remove(oldId);
            }
            if (recover && normalValue instanceof Set<?> && ((Set<?>) normalValue).contains(oldId)) {
                normalAfterRename = new HashSet<>();
                for (Object entry : (Set<?>) normalValue) {
                    if (!(entry instanceof String)) {
                        Log.w("TweakRecentPdf", "Cannot rename mixed-type normal history");
                        return;
                    }
                    normalAfterRename.add((String) entry);
                }
                normalAfterRename.remove(oldId);
            }
            ids.remove(oldId);
            ids.add(newId);
            Map<String, ?> metadata = snapshot;
            long last = Math.max(timestamp(metadata.get("recent:" + oldId)),
                timestamp(metadata.get("recent:" + newId)));
            String displayName = name;
            if (displayName == null || displayName.trim().isEmpty()) {
                Object current = metadata.get("recent_name:" + newId);
                if (!(current instanceof String) || ((String) current).isEmpty()) {
                    current = metadata.get("recent_name:" + oldId);
                }
                displayName = current instanceof String ? (String) current : null;
            }
            SharedPreferences.Editor edit = p.edit().remove("recent_name:" + oldId)
                .remove("recent:" + oldId).putStringSet(key, ids)
                .putLong("recent:" + newId, last);
            if (displayName != null && !displayName.trim().isEmpty()) {
                edit.putString("recent_name:" + newId, displayName);
            }
            if (recoveredAfterRename != null) {
                edit.putStringSet("recent_recovery", recoveredAfterRename);
            }
            if (normalAfterRename != null) {
                edit.putStringSet("recent", normalAfterRename);
            }
            edit.apply();
        } catch (RuntimeException error) {
            Log.w("TweakRecentPdf", "Could not rename PDF history", error);
        }
    }
}
