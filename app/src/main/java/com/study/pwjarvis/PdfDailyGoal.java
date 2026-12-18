package com.study.pwjarvis;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.*;

/** Count distinct pages opened while the optional goal is enabled. No tracking service. */
final class PdfDailyGoal {
    private static String today() {
        Calendar local=Calendar.getInstance();
        return local.get(Calendar.YEAR)+"-"+local.get(Calendar.DAY_OF_YEAR);
    }
    private static SharedPreferences store(Context c) {return c.getSharedPreferences("daily_pdf_goal",0);}
    static int goal(Context c) {
        try {return store(c).getInt("target",0);}
        catch(ClassCastException invalid) {return 0;}
    }
    static void set(Context c,int pages) {
        if(pages<=0) store(c).edit().clear().apply();
        else store(c).edit().putInt("target",pages).apply();
    }
    static int count(Context c) {
        SharedPreferences p=store(c);
        return today().equals(p.getString("day",""))?Math.max(0,p.getAll().size()-2):0;
    }
    static synchronized void opened(Context c,String id,int page) {
        int goal=goal(c);
        if(goal<=0) return;
        SharedPreferences p=store(c);
        String day=today();
        String key=PdfCovers.digest(id)+"-"+page;
        boolean rollover=!day.equals(p.getString("day",""));
        if(!rollover && (p.contains(key) || p.getAll().size()>=102)) return;
        SharedPreferences.Editor mark=p.edit();
        if(rollover) mark.clear().putInt("target",goal).putString("day",day);
        mark.putBoolean(key,true).apply();
    }
}
