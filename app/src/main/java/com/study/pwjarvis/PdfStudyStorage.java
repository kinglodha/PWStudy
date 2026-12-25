package com.study.pwjarvis;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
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
    private static boolean validDocument(Context context, String document) {
        return context != null && document != null && !document.isEmpty();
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
        if (!validDocument(c, document)) return result;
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
        return validDocument(c, document) && bookmarks(c, document).contains(page);
    }
    public static void toggleBookmark(Context c, String document, int page) {
        if (!validDocument(c, document) || page < 0) return;
        List<Integer> pages = bookmarks(c, document);
        if (pages.contains(page)) pages.remove(Integer.valueOf(page));
        else pages.add(page);
        Collections.sort(pages);
        JSONArray array = new JSONArray();
        for (Integer value : pages) array.put(value);
        prefs(c).edit().putString(bookmarksKey(document), array.toString()).apply();
    }
    public static String pageNote(Context c, String document, int page) {
        if (!validDocument(c, document) || page < 0) return "";
        return prefs(c).getString("note_" + key(document) + "_" + page, "");
    }
    public static void saveNote(Context c, String document, int page, String text) {
        if (!validDocument(c, document) || page < 0) return;
        String note = text == null ? "" : text.trim();
        if (note.length() > 4000) note = note.substring(0, 4000);
        SharedPreferences.Editor edit = prefs(c).edit();
        String k = "note_" + key(document) + "_" + page;
        if (note.isEmpty()) edit.remove(k); else edit.putString(k, note);
        edit.apply();
    }

    static boolean move(Context context,String oldId,String newId) {
        if(context==null || oldId==null || oldId.isEmpty() || newId==null || newId.isEmpty()) return false;
        if(oldId.equals(newId)) return true;
        try {
            SharedPreferences p=prefs(context);
            java.util.Map<String,?> snapshot=p.getAll();
            String prefix="note_"+key(oldId)+"_";
            java.util.LinkedHashMap<String,String> migrations=new java.util.LinkedHashMap<>();
            for(java.util.Map.Entry<String,?> entry:snapshot.entrySet()) {
                String from=entry.getKey(), to;
                if(from.equals(bookmarksKey(oldId))) to=bookmarksKey(newId);
                else if(from.startsWith(prefix)) to="note_"+key(newId)+"_"+from.substring(prefix.length());
                else continue;
                if(from.equals(to)) continue;
                if(snapshot.containsKey(to) || !(entry.getValue() instanceof String)) {
                    android.util.Log.w("TweakStudyPdf","Metadata destination conflict or invalid value: "+to);
                    return false;
                }
                migrations.put(from,to);
            }
            if(migrations.isEmpty()) return true;
            SharedPreferences.Editor update=p.edit();
            for(java.util.Map.Entry<String,String> migration:migrations.entrySet()) {
                update.putString(migration.getValue(),(String)snapshot.get(migration.getKey()));
                update.remove(migration.getKey());
            }
            return update.commit();
        } catch(RuntimeException unavailable) {
            android.util.Log.w("TweakStudyPdf","Could not migrate study metadata",unavailable);
            return false;
        }
    }
}
