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
import java.util.Map;

/** PWStudy-local bookmarks and plain-text page notes (not embedded into the source PDF). */
public final class PdfStudyStorage {
    private static final String PREFS = "pwstudy_study_pdf_metadata_v1";
    private PdfStudyStorage() {}

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static boolean validDocument(String document) {
        return document != null && !document.trim().isEmpty();
    }

    /** Return a typed string without allowing corrupt preference types to crash the reader. */
    private static String readString(SharedPreferences preferences, String name, String fallback) {
        try {
            return preferences.getString(name, fallback);
        } catch (ClassCastException corruptValue) {
            return fallback;
        }
    }

    /** New collision-resistant identity. The legacy key remains readable during migration. */
    private static String key(String document) {
        if (!validDocument(document)) return null;
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(document.getBytes(StandardCharsets.UTF_8));
            StringBuilder value = new StringBuilder(digest.length * 2);
            for (byte part : digest) {
                value.append(Character.forDigit((part >>> 4) & 0x0f, 16));
                value.append(Character.forDigit(part & 0x0f, 16));
            }
            return value.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("Android must provide SHA-256", impossible);
        }
    }

    /** Exact pre-upgrade key format. Never use this for new writes. */
    private static String legacyKey(String document) {
        return Integer.toHexString(document.hashCode()) + "_" + document.length();
    }

    private static String bookmarksKey(String document) {
        return "bookmarks_" + key(document);
    }

    private static String legacyBookmarksKey(String document) {
        return "bookmarks_" + legacyKey(document);
    }

    public static List<Integer> bookmarks(Context c, String document) {
        List<Integer> result = new ArrayList<>();
        if (!validDocument(document)) return result;
        SharedPreferences p = prefs(c);
        String modern = bookmarksKey(document);
        String legacy = legacyBookmarksKey(document);
        String selected = p.contains(modern) ? modern : legacy;
        String stored = readString(p, selected, "[]");
        try {
            JSONArray array = new JSONArray(stored);
            for (int i = 0; i < array.length(); i++) {
                int page = array.optInt(i, -1);
                if (page >= 0 && !result.contains(page)) result.add(page);
            }
        } catch (Exception ignored) {}
        Collections.sort(result);
        return result;
    }

    public static boolean isBookmarked(Context c, String document, int page) {
        return page >= 0 && bookmarks(c, document).contains(page);
    }

    public static void toggleBookmark(Context c, String document, int page) {
        if (!validDocument(document) || page < 0) return;
        List<Integer> pages = bookmarks(c, document);
        if (pages.contains(page)) pages.remove(Integer.valueOf(page));
        else pages.add(page);
        Collections.sort(pages);
        JSONArray array = new JSONArray();
        for (Integer value : pages) array.put(value);
        prefs(c).edit().putString(bookmarksKey(document), array.toString()).apply();
    }

    public static String pageNote(Context c, String document, int page) {
        if (!validDocument(document) || page < 0) return "";
        SharedPreferences p = prefs(c);
        String modern = "note_" + key(document) + "_" + page;
        String legacy = "note_" + legacyKey(document) + "_" + page;
        String selected = p.contains(modern) ? modern : legacy;
        return readString(p, selected, "");
    }

    public static void saveNote(Context c, String document, int page, String text) {
        if (!validDocument(document) || page < 0) return;
        String note = text == null ? "" : text.trim();
        if (note.length() > 4000) note = note.substring(0, 4000);
        String modern = "note_" + key(document) + "_" + page;
        // Keep an empty value as a tombstone so a legacy note cannot reappear.
        prefs(c).edit().putString(modern, note).apply();
    }

    /**
     * Copy metadata to the new identity without deleting legacy/source keys.
     * Existing destination values must agree with the source; conflicting data
     * aborts the complete migration instead of silently reporting success.
     */
    static boolean move(Context context, String oldId, String newId) {
        if (!validDocument(oldId) || !validDocument(newId)) return false;
        if (oldId.equals(newId)) return true;
        try {
            SharedPreferences p = prefs(context);
            Map<String, ?> all = p.getAll();
            SharedPreferences.Editor update = p.edit();
            boolean changed = false;
            String oldPrefix = "note_" + key(oldId) + "_";
            String newPrefix = "note_" + key(newId) + "_";

            int bookmarkCopy = copyIfCompatible(
                    p, update, bookmarksKey(oldId), bookmarksKey(newId));
            if (bookmarkCopy < 0) return false;
            changed |= bookmarkCopy > 0;

            for (Map.Entry<String, ?> entry : all.entrySet()) {
                String from = entry.getKey();
                if (!from.startsWith(oldPrefix)) continue;
                if (!(entry.getValue() instanceof String)) return false;
                String value = (String) entry.getValue();
                String destination = newPrefix + from.substring(oldPrefix.length());
                if (all.containsKey(destination)) {
                    Object existing = all.get(destination);
                    if (!(existing instanceof String) || !value.equals(existing)) return false;
                    continue;
                }
                update.putString(destination, value);
                changed = true;
            }
            return !changed || update.commit();
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    /** -1 means conflicting or unreadable data, 0 means no write was needed, 1 means staged. */
    private static int copyIfCompatible(SharedPreferences p,
            SharedPreferences.Editor update, String from, String to) {
        if (!p.contains(from)) return 0;
        String value = readString(p, from, null);
        if (value == null) return -1;
        if (p.contains(to)) {
            String existing = readString(p, to, null);
            return value.equals(existing) ? 0 : -1;
        }
        update.putString(to, value);
        return 1;
    }
}
