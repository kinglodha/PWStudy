package com.study.pwjarvis;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Per-document, offline PDF bookmarks. Page indexes are zero-based.
 * Bookmarks are stored independently from reader settings so resetting
 * appearance does not erase a student's navigation notes.
 */
public final class PdfBookmarks {
    private static final String PREFS = "tweak_pdf_bookmarks_v1";
    private static final String PREFIX = "bookmarks:";
    private static final int MAX_BOOKMARKS = 500;
    private static final int MAX_TITLE = 160;

    private PdfBookmarks() {}

    static final String[] LABELS={"None","🟡 Yellow","🟢 Green","🔵 Blue","🟣 Purple","🔴 Red","§ Section"};

    public static final class Entry {
        public final int page;
        public final String title;
        public final long createdAt;
        public final int label;

        public Entry(int page, String title, long createdAt) {
            this(page,title,createdAt,0);
        }

        Entry(int page,String title,long createdAt,int label) {
            if (page < 0) throw new IllegalArgumentException("Negative PDF page");
            this.label=label>=0 && label<LABELS.length?label:0;
            this.page = page;
            this.title = cleanTitle(title, page);
            this.createdAt = Math.max(0, createdAt);
        }
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Normalise content and file URIs without resolving them or reading document bytes. */
    private static String key(String documentUri) {
        if (documentUri == null || documentUri.trim().isEmpty())
            throw new IllegalArgumentException("Missing PDF identity");
        Uri uri = Uri.parse(documentUri.trim());
        return PREFIX + uri.toString();
    }

    private static String cleanTitle(String value, int page) {
        String title = value == null ? "" : value.replaceAll("[\\p{Cntrl}]", " ").trim();
        if (title.isEmpty()) title = "Page " + (page + 1);
        return title.length() > MAX_TITLE ? title.substring(0, MAX_TITLE) : title;
    }

    /** Read a bookmark preference without crashing on an incompatible legacy value type. */
    private static String readString(SharedPreferences preferences, String name, String fallback) {
        try {
            return preferences.getString(name, fallback);
        } catch (ClassCastException corruptValue) {
            android.util.Log.w("TweakPdfBookmarks",
                    "Ignoring bookmark preference with an incompatible value type", corruptValue);
            return fallback;
        }
    }

    private static JSONArray parse(String value) {
        try { return value == null ? new JSONArray() : new JSONArray(value); }
        catch (JSONException invalid) { return new JSONArray(); }
    }

    private static JSONObject encode(Entry entry) throws JSONException {
        return new JSONObject().put("page", entry.page)
                .put("title", entry.title).put("created", entry.createdAt).put("label",entry.label);
    }

    /** Malformed individual records are ignored, preserving other saved bookmarks. */
    public static List<Entry> list(Context context, String documentUri) {
        JSONArray records = parse(readString(prefs(context), key(documentUri), null));
        ArrayList<Entry> entries = new ArrayList<>();
        for (int i = 0; i < records.length() && entries.size() < MAX_BOOKMARKS; i++) {
            JSONObject record = records.optJSONObject(i);
            if (record == null) continue;
            int page = record.optInt("page", -1);
            if (page < 0) continue;
            Entry entry = new Entry(page, record.optString("title", ""),
                    record.optLong("created", 0L),record.optInt("label",0));
            boolean duplicate = false;
            for (Entry saved : entries) {
                if (saved.page == page) { duplicate = true; break; }
            }
            if (!duplicate) entries.add(entry);
        }
        Collections.sort(entries, Comparator.comparingInt(e -> e.page));
        return Collections.unmodifiableList(entries);
    }

    /** Adds or renames the bookmark at the specified page. */
    public static boolean save(Context context, String documentUri, int page, String title) {
        return save(context,documentUri,page,title,-1);
    }

    public static boolean save(Context context,String documentUri,int page,String title,int label) {
        if (page < 0) throw new IllegalArgumentException("Negative PDF page");
        List<Entry> old = list(context, documentUri);
        ArrayList<Entry> updated = new ArrayList<>(old.size() + 1);
        long timestamp = System.currentTimeMillis();
        boolean found = false;
        for (Entry entry : old) {
            if (entry.page == page) {
                updated.add(new Entry(page, title, entry.createdAt, label<0?entry.label:label));
                found = true;
            } else updated.add(entry);
        }
        if (!found) {
            if (updated.size() >= MAX_BOOKMARKS) return false;
            updated.add(new Entry(page, title, timestamp,label));
        }
        return persist(context, documentUri, updated);
    }

    public static boolean remove(Context context, String documentUri, int page) {
        if (page < 0) return false;
        List<Entry> old = list(context, documentUri);
        ArrayList<Entry> updated = new ArrayList<>(old.size());
        for (Entry entry : old) if (entry.page != page) updated.add(entry);
        return updated.size() != old.size() && persist(context, documentUri, updated);
    }

    public static boolean contains(Context context, String documentUri, int page) {
        for (Entry entry : list(context, documentUri)) if (entry.page == page) return true;
        return false;
    }

    public static boolean clear(Context context, String documentUri) {
        return prefs(context).edit().remove(key(documentUri)).commit();
    }

    /** Called after a successful document rename, not before it. */
    public static boolean move(Context context, String oldUri, String newUri) {
        String from = key(oldUri), to = key(newUri);
        if (from.equals(to)) return true;
        SharedPreferences p = prefs(context);
        if (!p.contains(from)) return true;
        if (p.contains(to)) return false; // Never silently overwrite destination notes.
        String json = readString(p, from, null);
        if (json == null) return false;
        try {
            new JSONArray(json);
        } catch (JSONException invalid) {
            return false;
        }
        return p.edit().putString(to, json).remove(from).commit();
    }

    /** Copy for the UI without granting or transferring PDF access permissions. */
    public static String exportJson(Context context, String documentUri) {
        return readString(prefs(context), key(documentUri), "[]");
    }

    /** Validate complete backup before replacing any existing bookmarks. */
    public static boolean importJson(Context context, String documentUri, String json)
            throws JSONException {
        if (json == null || json.length() > 200_000)
            throw new JSONException("Bookmark backup too large");
        JSONArray input = new JSONArray(json);
        if (input.length() > MAX_BOOKMARKS)
            throw new JSONException("Too many PDF bookmarks");
        ArrayList<Entry> imported = new ArrayList<>();
        for (int i = 0; i < input.length(); i++) {
            JSONObject record = input.getJSONObject(i);
            int page = record.getInt("page");
            if (page < 0) throw new JSONException("Invalid PDF page");
            for (Entry previous : imported) {
                if (previous.page == page) throw new JSONException("Duplicate PDF page");
            }
            imported.add(new Entry(page, record.optString("title", ""),
                    record.optLong("created", 0L),record.optInt("label",0)));
        }
        return persist(context, documentUri, imported);
    }

    private static boolean persist(Context context, String documentUri, List<Entry> entries) {
        JSONArray data = new JSONArray();
        try {
            for (Entry entry : entries) data.put(encode(entry));
        } catch (JSONException invalid) {
            return false;
        }
        return prefs(context).edit().putString(key(documentUri), data.toString()).commit();
    }
}
