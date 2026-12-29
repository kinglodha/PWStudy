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
        if(!PdfRecentHistory.isValidId(id) || page<0 || b==null
                || !PdfReaderSettings.rememberPage(c)
                || !b.containsKey("pdf_viewport_zoom")
                || !b.containsKey("pdf_center_x") || !b.containsKey("pdf_center_y")
                || !b.containsKey("pdf_rotation") || !b.containsKey("pdf_fit_width")) return;
        try {
            float zoom=b.getFloat("pdf_viewport_zoom");
            float x=b.getFloat("pdf_center_x");
            float y=b.getFloat("pdf_center_y");
            int rotation=b.getInt("pdf_rotation");
            // Keep the last known-good viewport if a transient layout or gesture
            // produces incomplete or invalid state; load() applies these same bounds.
            if(!validZoom(zoom) || !validUnit(x) || !validUnit(y)
                    || rotation<0 || rotation>=360 || rotation%90!=0) return;
            JSONObject value=new JSONObject().put("page",page).put("rotation",rotation)
                    .put("fit",b.getBoolean("pdf_fit_width")).put("zoom",zoom)
                    .put("x",x).put("y",y);
            prefs(c).edit().putString(key(id),value.toString()).apply();
        } catch (Exception unavailable) { /* Page resume is independent of this preference. */ }
    }
    private static boolean validZoom(float value) {
        return !Float.isNaN(value) && !Float.isInfinite(value) && value>=.5f && value<=64f;
    }
    private static boolean validUnit(float value) {
        return !Float.isNaN(value) && !Float.isInfinite(value) && value>=0f && value<=1f;
    }
    private static int exactInt(JSONObject value,String json,String field) throws Exception {
        Object raw=value.get(field);
        if(!(raw instanceof Number)) throw new IllegalArgumentException("Expected integer: "+field);
        // JSONObject may represent decimal tokens as Double on Android. Read the
        // original token too, so 2.0000000000000001 cannot become 2.0 first.
        // Ignore key-like text inside escaped JSON string values.
        String property="(?<!\\\\)\\\""+java.util.regex.Pattern.quote(field)+"\\\"\\\\s*:\\\\s*(-?(?:0|[1-9][0-9]*)(?:\\\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?)";
        java.util.regex.Matcher matcher=java.util.regex.Pattern.compile(property).matcher(json);
        if(!matcher.find()) throw new IllegalArgumentException("Missing integer token: "+field);
        String token=matcher.group(1);
        if(matcher.find()) throw new IllegalArgumentException("Duplicate integer field: "+field);
        try {
            return new java.math.BigDecimal(token).intValueExact();
        } catch (NumberFormatException | ArithmeticException invalid) {
            throw new IllegalArgumentException("Expected exact integer: "+field, invalid);
        }
    }
    static Bundle load(Context c,String id,int page) {
        if (!PdfRecentHistory.isValidId(id) || page < 0) return null;
        try {
            String json=prefs(c).getString(key(id),null);
            if(json==null) return null;
            JSONObject value=new JSONObject(json);
            if(exactInt(value,json,"page")!=page) return null;
            float zoom=(float)value.getDouble("zoom"),x=(float)value.getDouble("x"),y=(float)value.getDouble("y");
            int rotation=exactInt(value,json,"rotation");
            if(!validZoom(zoom) || !validUnit(x) || !validUnit(y)
                    || rotation<0 || rotation>=360 || rotation%90!=0) return null;
            Bundle b=new Bundle();
            b.putFloat("pdf_viewport_zoom",zoom);b.putFloat("pdf_center_x",x);b.putFloat("pdf_center_y",y);
            b.putInt("pdf_rotation",rotation);b.putBoolean("pdf_fit_width",value.getBoolean("fit"));
            return b;
        } catch(Exception unavailable) { return null; }
    }
    static void move(Context c,String oldId,String newId) {
        if (!PdfRecentHistory.isValidId(oldId) || !PdfRecentHistory.isValidId(newId)) return;
        try {
            String old=key(oldId), dest=key(newId);
            SharedPreferences p=prefs(c);
            if(p.contains(old)&&!p.contains(dest)) p.edit().putString(dest,p.getString(old,null)).remove(old).apply();
        } catch(RuntimeException ignored) {}
    }
    static void opened(Context c,String id) {
        if (!PdfRecentHistory.isValidId(id)) return;
        try {
            SharedPreferences store=c.getSharedPreferences("pdf_manager",Context.MODE_PRIVATE);
            java.util.Set<String> unread=new java.util.HashSet<>(store.getStringSet("unread",java.util.Collections.emptySet()));
            if(unread.remove(id)) store.edit().putStringSet("unread",unread).apply();
        } catch(RuntimeException ignored) {}
    }
}
