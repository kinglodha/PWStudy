package com.study.pwjarvis;

import android.content.Context;
import android.content.SharedPreferences;

/** Local reading position for library display, independent of resume-page preference. */
public final class PdfReadingProgress {
    private PdfReadingProgress(){}
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("pdf_reading_progress_v1",Context.MODE_PRIVATE);}
    public static synchronized void record(Context c,String id,int page,int total){
        if(!PdfRecentHistory.isValidId(id)||total<=0||page<0||page>=total)return;
        // Position is not proof the document has been completely read.
        int percent=(int)Math.round(100.0*(page+1)/total);
        try {
            prefs(c).edit().putInt(id,Math.max(1,Math.min(100,percent))).apply();
        } catch(RuntimeException error) {
            android.util.Log.w("TweakPdfProgress","Could not save PDF reading progress",error);
        }
    }
    public static synchronized int percent(Context c,String id){
        if(!PdfRecentHistory.isValidId(id))return 0;
        try {
            return Math.max(0,Math.min(100,prefs(c).getInt(id,0)));
        } catch(RuntimeException error) {
            android.util.Log.w("TweakPdfProgress","Could not read PDF reading progress",error);
            return 0;
        }
    }
    public static synchronized void move(Context c,String oldId,String newId){
        if(!PdfRecentHistory.isValidId(oldId)||!PdfRecentHistory.isValidId(newId)||oldId.equals(newId))return;
        try {
            SharedPreferences p=prefs(c);
            if(!p.contains(oldId))return;
            if(p.contains(newId))
                throw new IllegalStateException("Destination already has reading progress");
            int progress=p.getInt(oldId,0);
            if(!p.edit().putInt(newId,Math.max(0,Math.min(100,progress))).remove(oldId).commit())
                throw new IllegalStateException("Could not persist PDF reading progress migration");
        } catch(RuntimeException error) {
            android.util.Log.w("TweakPdfProgress","Could not migrate PDF reading progress",error);
            throw error;
        }
    }
}
