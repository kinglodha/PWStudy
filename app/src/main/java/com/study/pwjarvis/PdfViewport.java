package com.study.pwjarvis;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import org.json.JSONObject;

/** Normalized page center is independent of rendered resolution and screen orientation. */
final class PdfViewport {
    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("pwstudy_pdf_settings",Context.MODE_PRIVATE);
    }
    private static String key(String id) { return "viewport:"+PdfCovers.digest(id); }
    static void save(Context c,String id,int page,Bundle b) {
        if(id==null || !PdfReaderSettings.rememberPage(c) || !b.containsKey("pdf_center_x")) return;
        try {
            JSONObject value=new JSONObject().put("page",page).put("rotation",b.getInt("pdf_rotation"))
                    .put("fit",b.getBoolean("pdf_fit_width")).put("zoom",b.getFloat("pdf_viewport_zoom"))
                    .put("x",b.getFloat("pdf_center_x")).put("y",b.getFloat("pdf_center_y"));
            prefs(c).edit().putString(key(id),value.toString()).apply();
        } catch (Exception unavailable) { /* Page resume is independent of this preference. */ }
    }
    static Bundle load(Context c,String id,int page) {
        try {
            String json=prefs(c).getString(key(id),null);
            if(json==null) return null;
            JSONObject value=new JSONObject(json);
            if(value.getInt("page")!=page) return null;
            float zoom=(float)value.getDouble("zoom"),x=(float)value.getDouble("x"),y=(float)value.getDouble("y");
            int rotation=value.getInt("rotation");
            if(!(zoom>=.5f && zoom<=64 && x>=0 && x<=1 && y>=0 && y<=1)
                    || rotation<0 || rotation>=360 || rotation%90!=0) return null;
            Bundle b=new Bundle();
            b.putFloat("pdf_viewport_zoom",zoom);b.putFloat("pdf_center_x",x);b.putFloat("pdf_center_y",y);
            b.putInt("pdf_rotation",rotation);b.putBoolean("pdf_fit_width",value.getBoolean("fit"));
            return b;
        } catch(Exception unavailable) { return null; }
    }
    static void move(Context c,String oldId,String newId) {
        try {
            String old=key(oldId), dest=key(newId);
            SharedPreferences p=prefs(c);
            if(p.contains(old)&&!p.contains(dest)) p.edit().putString(dest,p.getString(old,null)).remove(old).apply();
        } catch(RuntimeException ignored) {}
    }
    static void opened(Context c,String id) {
        try {
            SharedPreferences store=c.getSharedPreferences("pdf_manager",Context.MODE_PRIVATE);
            java.util.Set<String> unread=new java.util.HashSet<>(store.getStringSet("unread",java.util.Collections.emptySet()));
            if(unread.remove(id)) store.edit().putStringSet("unread",unread).apply();
        } catch(RuntimeException ignored) {}
    }
}
