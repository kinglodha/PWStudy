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
        String stored = p.contains(modern) ? p.getString(modern, "[]")
                : p.getString(legacy, "[]");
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
        return p.getString(p.contains(modern) ? modern : legacy, "");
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
     * Keeping source keys makes interrupted file moves recoverable and avoids
     * destroying ambiguous legacy records created by the old hash scheme.
     */
    static boolean move(Context context, String oldId, String newId) {
        if (!validDocument(oldId) || !validDocument(newId)) return false;
        if (oldId.equals(newId)) return true;
        try {
            SharedPreferences p = prefs(context);
            Map<String, ?> all = p.getAll();
            SharedPreferences.Editor update = p.edit();
            boolean changed = false;
            String[] oldPrefixes = {
                    "note_" + key(oldId) + "_",
                    "note_" + legacyKey(oldId) + "_"
            };
            String[] newPrefixes = {
                    "note_" + key(newId) + "_",
                    "note_" + key(newId) + "_"
            };

            changed |= copyIfAbsent(p, update, bookmarksKey(oldId), bookmarksKey(newId));
            changed |= copyIfAbsent(p, update, legacyBookmarksKey(oldId), bookmarksKey(newId));

            for (Map.Entry<String, ?> entry : all.entrySet()) {
                String from = entry.getKey();
                String destination = null;
                for (int i = 0; i < oldPrefixes.length; i++) {
                    if (from.startsWith(oldPrefixes[i])) {
                        destination = newPrefixes[i] + from.substring(oldPrefixes[i].length());
                        break;
                    }
                }
                if (destination == null || p.contains(destination)
                        || !(entry.getValue() instanceof String)) continue;
                update.putString(destination, (String) entry.getValue());
                changed = true;
            }
            return !changed || update.commit();
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    private static boolean copyIfAbsent(SharedPreferences p,
            SharedPreferences.Editor update, String from, String to) {
        if (!p.contains(from) || p.contains(to)) return false;
        String value = p.getString(from, null);
        if (value == null) return false;
        update.putString(to, value);
        return true;
    }
}
