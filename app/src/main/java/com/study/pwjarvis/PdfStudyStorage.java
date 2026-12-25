package com.study.pwjarvis;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** PWStudy-local bookmarks and plain-text page notes (not embedded into the source PDF). */
public final class PdfStudyStorage {
    private static final String PREFS = "pwstudy_study_pdf_metadata_v1";
    private PdfStudyStorage() {}

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
    private static String key(String document) {
        return Integer.toHexString(document == null ? 0 : document.hashCode())
                + "_" + (document == null ? 0 : document.length());
    }
    private static String bookmarksKey(String document) {
        return "bookmarks_" + key(document);
    }
    public static List<Integer> bookmarks(Context c, String document) {
        List<Integer> result = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(prefs(c).getString(bookmarksKey(document), "[]"));
            for (int i = 0; i < array.length(); i++) {
                int page = array.optInt(i, -1);
                if (page >= 0 && !result.contains(page)) result.add(page);
            }
        } catch (Exception ignored) {}
        Collections.sort(result);
        return result;
    }
    public static boolean isBookmarked(Context c, String document, int page) {
        return bookmarks(c, document).contains(page);
    }
    public static void toggleBookmark(Context c, String document, int page) {
        List<Integer> pages = bookmarks(c, document);
        if (pages.contains(page)) pages.remove(Integer.valueOf(page));
        else pages.add(page);
        Collections.sort(pages);
        JSONArray array = new JSONArray();
        for (Integer value : pages) array.put(value);
        prefs(c).edit().putString(bookmarksKey(document), array.toString()).apply();
    }
    public static String pageNote(Context c, String document, int page) {
        return prefs(c).getString("note_" + key(document) + "_" + page, "");
    }
    public static void saveNote(Context c, String document, int page, String text) {
        String note = text == null ? "" : text.trim();
        if (note.length() > 4000) note = note.substring(0, 4000);
        SharedPreferences.Editor edit = prefs(c).edit();
        String k = "note_" + key(document) + "_" + page;
        if (note.isEmpty()) edit.remove(k); else edit.putString(k, note);
        edit.apply();
    }

    /**
     * Copies study metadata to the new document identity before cleaning old keys.
     * A failed copy never removes the source. A failed cleanup leaves both copies.
     * This method is called by the PDF manager's background file-operation executor.
     */
    static boolean move(Context context, String oldId, String newId) {
        if (context == null || oldId == null || newId == null
                || oldId.isEmpty() || newId.isEmpty()) return false;
        if (oldId.equals(newId)) return true;
        try {
            SharedPreferences p = prefs(context);
            Map<String, ?> snapshot = p.getAll();
            Map<String, String> transfers = new LinkedHashMap<>();
            String oldBookmark = bookmarksKey(oldId);
            String newBookmark = bookmarksKey(newId);
            String oldPrefix = "note_" + key(oldId) + "_";
            String newPrefix = "note_" + key(newId) + "_";

            for (Map.Entry<String, ?> entry : snapshot.entrySet()) {
                String from = entry.getKey();
                String to;
                if (from.equals(oldBookmark)) {
                    to = newBookmark;
                } else if (from.startsWith(oldPrefix)) {
                    to = newPrefix + from.substring(oldPrefix.length());
                } else {
                    continue;
                }
                if (!(entry.getValue() instanceof String)) return false;
                if (from.equals(to)) return false;
                if (snapshot.containsKey(to)
                        && !Objects.equals(snapshot.get(to), entry.getValue())) return false;
                transfers.put(from, to);
            }

            if (transfers.isEmpty()) return true;

            SharedPreferences.Editor copy = p.edit();
            for (Map.Entry<String, String> transfer : transfers.entrySet()) {
                String to = transfer.getValue();
                if (!snapshot.containsKey(to)) {
                    copy.putString(to, (String) snapshot.get(transfer.getKey()));
                }
            }
            if (!copy.commit()) return false;

            Map<String, ?> copied = p.getAll();
            SharedPreferences.Editor cleanup = p.edit();
            boolean hasCleanup = false;
            for (Map.Entry<String, String> transfer : transfers.entrySet()) {
                String from = transfer.getKey();
                String to = transfer.getValue();
                if (copied.containsKey(to)
                        && Objects.equals(copied.get(to), snapshot.get(from))) {
                    cleanup.remove(from);
                    hasCleanup = true;
                }
            }
            return !hasCleanup || cleanup.commit();
        } catch (RuntimeException unavailable) {
            return false;
        }
    }
}
