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
import java.util.Locale;

/** PWStudy-local bookmarks and plain-text page notes (not embedded into the source PDF). */
public final class PdfStudyStorage {
    private static final String PREFS = "pwstudy_study_pdf_metadata_v1";
    private PdfStudyStorage() {}

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
    private static boolean valid(Context context, String document, int page) {
        return context != null && document != null && !document.isEmpty() && page >= 0;
    }
    private static String key(String document) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(document.getBytes(StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder(digest.length * 2);
            for (byte value : digest) {
                out.append(String.format(Locale.ROOT, "%02x", value & 0xff));
            }
            return out.toString();
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("Android must provide SHA-256", unavailable);
        }
    }
    /** Previous key format retained only for read compatibility. */
    private static String legacyKey(String document) {
        return Integer.toHexString(document.hashCode()) + "_" + document.length();
    }
    private static String bookmarksKey(String document) {
        return "bookmarks_" + key(document);
    }
    private static String legacyBookmarksKey(String document) {
        return "bookmarks_" + legacyKey(document);
    }
    private static String notePrefix(String document) {
        return "note_" + key(document) + "_";
    }
    private static String legacyNotePrefix(String document) {
        return "note_" + legacyKey(document) + "_";
    }
    public static List<Integer> bookmarks(Context c, String document) {
        List<Integer> result = new ArrayList<>();
        if (c == null || document == null || document.isEmpty()) return result;
        try {
            SharedPreferences p = prefs(c);
            String json = p.contains(bookmarksKey(document))
                    ? p.getString(bookmarksKey(document), "[]")
                    : p.getString(legacyBookmarksKey(document), "[]");
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) {
                int page = array.optInt(i, -1);
                if (page >= 0 && !result.contains(page)) result.add(page);
            }
        } catch (Exception ignored) {}
        Collections.sort(result);
        return result;
    }
    public static boolean isBookmarked(Context c, String document, int page) {
        return valid(c, document, page) && bookmarks(c, document).contains(page);
    }
    public static void toggleBookmark(Context c, String document, int page) {
        if (!valid(c, document, page)) return;
        List<Integer> pages = bookmarks(c, document);
        if (pages.contains(page)) pages.remove(Integer.valueOf(page));
        else pages.add(page);
        Collections.sort(pages);
        JSONArray array = new JSONArray();
        for (Integer value : pages) array.put(value);
        prefs(c).edit().putString(bookmarksKey(document), array.toString()).apply();
    }
    public static String pageNote(Context c, String document, int page) {
        if (!valid(c, document, page)) return "";
        try {
            SharedPreferences p = prefs(c);
            String current = "note_" + key(document) + "_" + page;
            if (p.contains(current)) return p.getString(current, "");
            return p.getString("note_" + legacyKey(document) + "_" + page, "");
        } catch (RuntimeException unavailable) {
            return "";
        }
    }
    public static void saveNote(Context c, String document, int page, String text) {
        if (!valid(c, document, page)) return;
        String note = text == null ? "" : text.trim();
        if (note.length() > 4000) note = note.substring(0, 4000);
        String k = "note_" + key(document) + "_" + page;
        // Keep an empty value as a tombstone so a cleared legacy note cannot reappear.
        prefs(c).edit().putString(k, note).apply();
    }

    static void move(Context context, String oldId, String newId) {
        if (context == null || oldId == null || oldId.isEmpty()
                || newId == null || newId.isEmpty() || oldId.equals(newId)) return;
        try {
            SharedPreferences p = prefs(context);
            SharedPreferences.Editor update = p.edit();
            String[] prefixes = {notePrefix(oldId), legacyNotePrefix(oldId)};
            String[] destinations = {notePrefix(newId), notePrefix(newId)};
            for (java.util.Map.Entry<String, ?> entry : p.getAll().entrySet()) {
                String from = entry.getKey();
                String target = null;
                if (from.equals(bookmarksKey(oldId))
                        || from.equals(legacyBookmarksKey(oldId))) {
                    target = bookmarksKey(newId);
                } else {
                    for (int i = 0; i < prefixes.length; i++) {
                        if (from.startsWith(prefixes[i])) {
                            target = destinations[i] + from.substring(prefixes[i].length());
                            break;
                        }
                    }
                }
                if (target != null && !p.contains(target)
                        && entry.getValue() instanceof String) {
                    update.putString(target, (String) entry.getValue());
                }
            }
            // Old keys are deliberately retained until a separate verified cleanup exists.
            update.apply();
        } catch (RuntimeException unavailable) {
            // Keep the original entries; callers must treat this migration as best-effort.
        }
    }
}
