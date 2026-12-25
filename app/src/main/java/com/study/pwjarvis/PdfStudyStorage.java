package com.study.pwjarvis;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** PWStudy-local bookmarks and plain-text page notes (not embedded into the source PDF). */
public final class PdfStudyStorage {
    private static final String PREFS = "pwstudy_study_pdf_metadata_v1";
    private PdfStudyStorage() {}

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
    private static boolean valid(String document, int page) {
        return document != null && !document.trim().isEmpty() && page >= 0;
    }
    /** Collision-resistant namespace for new metadata keys. */
    private static String key(String document) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(document.getBytes(StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder(digest.length * 2);
            for (byte value : digest) out.append(String.format(java.util.Locale.ROOT, "%02x", value & 0xff));
            return out.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required by Android", impossible);
        }
    }
    /** Original hashCode/length namespace, retained only for reading older installs. */
    private static String legacyKey(String document) {
        return Integer.toHexString(document.hashCode()) + "_" + document.length();
    }
    private static String bookmarksKey(String document) {
        return "bookmarks_" + key(document);
    }
    private static String legacyBookmarksKey(String document) {
        return "bookmarks_" + legacyKey(document);
    }
    private static String readString(SharedPreferences p, String current, String legacy, String fallback) {
        try {
            java.util.Map<String, ?> values = p.getAll();
            Object value = values.containsKey(current) ? values.get(current) : values.get(legacy);
            return value instanceof String ? (String) value : fallback;
        } catch (RuntimeException unavailable) {
            return fallback;
        }
    }
    public static List<Integer> bookmarks(Context c, String document) {
        List<Integer> result = new ArrayList<>();
        if (c == null || document == null || document.trim().isEmpty()) return result;
        try {
            SharedPreferences p = prefs(c);
            JSONArray array = new JSONArray(readString(p, bookmarksKey(document),
                    legacyBookmarksKey(document), "[]"));
            for (int i = 0; i < array.length(); i++) {
                int page = array.optInt(i, -1);
                if (page >= 0 && !result.contains(page)) result.add(page);
            }
        } catch (Exception ignored) {}
        Collections.sort(result);
        return result;
    }
    public static boolean isBookmarked(Context c, String document, int page) {
        return valid(document, page) && bookmarks(c, document).contains(page);
    }
    public static void toggleBookmark(Context c, String document, int page) {
        if (c == null || !valid(document, page)) return;
        List<Integer> pages = bookmarks(c, document);
        if (pages.contains(page)) pages.remove(Integer.valueOf(page));
        else pages.add(page);
        Collections.sort(pages);
        JSONArray array = new JSONArray();
        for (Integer value : pages) array.put(value);
        prefs(c).edit().putString(bookmarksKey(document), array.toString()).apply();
    }
    public static String pageNote(Context c, String document, int page) {
        if (c == null || !valid(document, page)) return "";
        return readString(prefs(c), "note_" + key(document) + "_" + page,
                "note_" + legacyKey(document) + "_" + page, "");
    }
    public static void saveNote(Context c, String document, int page, String text) {
        if (c == null || !valid(document, page)) return;
        String note = text == null ? "" : text.trim();
        if (note.length() > 4000) note = note.substring(0, 4000);
        String k = "note_" + key(document) + "_" + page;
        SharedPreferences.Editor edit = prefs(c).edit();
        // Keep an empty value as a tombstone so a legacy fallback cannot resurrect a cleared note.\n        edit.putString(k, note);
        edit.apply();
    }

    static void move(Context context, String oldId, String newId) {
        if (context == null || oldId == null || newId == null
                || oldId.trim().isEmpty() || newId.trim().isEmpty() || oldId.equals(newId)) return;
        try {
            SharedPreferences p = prefs(context);
            java.util.Map<String, ?> snapshot = p.getAll();
            SharedPreferences.Editor update = p.edit();
            String oldPrefix = "note_" + key(oldId) + "_";
            String oldLegacyPrefix = "note_" + legacyKey(oldId) + "_";
            String newPrefix = "note_" + key(newId) + "_";
            String oldBookmarks = bookmarksKey(oldId);
            String oldLegacyBookmarks = legacyBookmarksKey(oldId);
            String newBookmarks = bookmarksKey(newId);
            for (java.util.Map.Entry<String, ?> entry : snapshot.entrySet()) {
                String from = entry.getKey();
                String to = null;
                boolean legacy = false;
                if (from.equals(oldBookmarks)) to = newBookmarks;
                else if (from.equals(oldLegacyBookmarks)) { to = newBookmarks; legacy = true; }
                else if (from.startsWith(oldPrefix)) to = newPrefix + from.substring(oldPrefix.length());
                else if (from.startsWith(oldLegacyPrefix)) {
                    to = newPrefix + from.substring(oldLegacyPrefix.length());
                    legacy = true;
                }
                if (to == null || snapshot.containsKey(to) || !(entry.getValue() instanceof String)) continue;
                update.putString(to, (String) entry.getValue());
                // Legacy keys may be shared by different document IDs because the
                // old hashCode/length scheme collides. Copy, never delete, them.
                if (!legacy) update.remove(from);
            }
            update.apply();
        } catch (RuntimeException unavailable) {
            // Keep the source metadata intact when migration cannot be completed.
        }
    }
}
