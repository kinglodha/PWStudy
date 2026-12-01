package com.study.pwjarvis;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import java.util.*;

/** Device-local history shared by the reader, home and PDF library. */
public final class PdfRecentHistory {
    private PdfRecentHistory() {}
    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("pdf_manager", Context.MODE_PRIVATE);
    }
    public static List<String> ids(Context c) {
        List<String> ids = new ArrayList<>();
        Object saved = prefs(c).getAll().get("recent");
        if (saved instanceof Set<?>) for (Object value : (Set<?>) saved) {
            if (value instanceof String) { String id = (String) value; if (!id.isEmpty() && (id.startsWith("/") || "content".equals(Uri.parse(id).getScheme()))) ids.add(id); }
        }
        ids.sort((a,b) -> Long.compare(time(c,b),time(c,a)));
        return ids;
    }
    public static long time(Context c,String id) {
        Object value = prefs(c).getAll().get("recent:"+id);
        return value instanceof Number ? ((Number) value).longValue() : 0;
    }
    public static String name(Context c,String id) {
        Object value=prefs(c).getAll().get("recent_name:"+id);
        String saved=value instanceof String ? (String) value : null;
        if(saved!=null&&!saved.isEmpty())return saved;
        String part=Uri.parse(id).getLastPathSegment();
        if(part==null)return "PDF";
        return part.substring(part.lastIndexOf('/')+1);
    }
    public static void record(Context c,String id,String name) {
        if(id==null||id.isEmpty())return;
        SharedPreferences p=prefs(c);
        Set<String> ids=new HashSet<>(ids(c));
        ids.add(id);
        p.edit().putStringSet("recent",ids)
            .putString("recent_name:"+id,name)
            .putLong("recent:"+id,System.currentTimeMillis()).apply();
    }
    public static void rename(Context c,String oldId,String newId,String name) {
        SharedPreferences p=prefs(c);
        Set<String> ids=new HashSet<>(ids(c));
        if(!ids.remove(oldId)&&!ids.contains(newId))return;
        ids.add(newId);
        long last=Math.max(time(c,oldId),time(c,newId));
        p.edit().remove("recent_name:"+oldId).remove("recent:"+oldId)
            .putStringSet("recent",ids).putString("recent_name:"+newId,name)
            .putLong("recent:"+newId,last).apply();
    }
}
