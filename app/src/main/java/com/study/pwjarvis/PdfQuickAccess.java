package com.study.pwjarvis;

import android.app.*;
import android.appwidget.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.service.quicksettings.TileService;
import android.view.View;
import android.widget.RemoteViews;
import java.util.*;

public final class PdfQuickAccess {
    private PdfQuickAccess() {}
    private static final int FLAGS=PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
    private static final int[] TITLES={R.id.book_one,R.id.book_two,R.id.book_three};
    private static final int[] BARS={R.id.read_one,R.id.read_two,R.id.read_three};

    static Intent library(Context app,String mode) {
        return new Intent(app,PdfManagerActivity.class).setAction(Intent.ACTION_VIEW)
                .putExtra("library_mode",mode).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }
    static Intent reader(Context app,String id) {
        if(id==null || id.isEmpty()) return library(app,"Recent");
        Intent intent=new Intent(app,PdfActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if(id.startsWith("/")) return intent.putExtra("file_path",id);
        Uri uri=Uri.parse(id);
        if("content".equals(uri.getScheme()) || "file".equals(uri.getScheme())) return intent.setData(uri);
        return library(app,"Recent");
    }
    static List<String> books(Context app,boolean pins) {
        SharedPreferences p=app.getSharedPreferences("pdf_manager",0);
        Set<String> hidden=p.getStringSet("excluded_folders",Collections.emptySet());
        List<String> entries=pins ? new ArrayList<>(p.getStringSet("pinned",Collections.emptySet()))
                : new ArrayList<>(PdfRecentHistory.ids(app));
        if(pins) Collections.sort(entries,(a,b)->Long.compare(PdfRecentHistory.time(app,b),PdfRecentHistory.time(app,a)));
        List<String> available=new ArrayList<>();
        for(String id:entries) {
            boolean skip=false;
            for(String folder:hidden) if(id.startsWith(folder+"/")) { skip=true; break; }
            if(!skip) available.add(id);
            if(available.size()==3) break;
        }
        return available;
    }
    private static PendingIntent open(Context c,Intent intent,int request) {
        return PendingIntent.getActivity(c,request,intent,FLAGS);
    }
    static void shortcuts(Context app) {
        if(Build.VERSION.SDK_INT<25) return;
        try {
            ShortcutManager manager=app.getSystemService(ShortcutManager.class);
            if(manager==null || manager.isRateLimitingActive()) return;
            Intent main=app.getPackageManager().getLaunchIntentForPackage(app.getPackageName());
            if(main==null || main.getComponent()==null) return;
            String key="shortcuts:"+main.getComponent().flattenToString();
            SharedPreferences p=app.getSharedPreferences("quick_access",0);
            if(p.getBoolean(key,false) && manager.getDynamicShortcuts().size()>=3) return;
            List<ShortcutInfo> shortcuts=new ArrayList<>();
            String[] names={"Recent PDFs","Favorites","Scan PDFs"};
            String[] modes={"Recent","Favorites","Scan"};
            for(int i=0;i<Math.min(3,manager.getMaxShortcutCountPerActivity());i++) {
                shortcuts.add(new ShortcutInfo.Builder(app,"library-"+modes[i]).setActivity(main.getComponent())
                    .setIcon(Icon.createWithResource(app,R.mipmap.ic_launcher))
                    .setShortLabel(names[i]).setRank(i).setIntent(library(app,modes[i])).build());
            }
            if(manager.addDynamicShortcuts(shortcuts)) p.edit().clear().putBoolean(key,true).apply();
        } catch(RuntimeException ignored) { }
    }

    public static class Continue extends AppWidgetProvider {
        @Override public void onUpdate(Context context,AppWidgetManager mgr,int[] ids) {
            try { for(int id:ids) fill(context,mgr,id,this instanceof Pins,this instanceof Search); }
            catch(RuntimeException e) { PdfDiagnostics.failure(context,"Widget",e); }
        }
    }
    public static final class Pins extends Continue {}
    public static final class Search extends Continue {}

    private static void fill(Context c,AppWidgetManager manager,int id,boolean pins,boolean search) {
        RemoteViews view=new RemoteViews(c.getPackageName(),R.layout.pdf_widget);
        view.setTextViewText(R.id.widget_title,c.getString(search?R.string.widget_search:pins?
                R.string.widget_pinned:R.string.widget_continue));
        view.setOnClickPendingIntent(R.id.widget_title,open(c,library(c,search?"Search":pins?"Library":"Recent"),id*4));
        if(!search) {
            List<String> entries=books(c,pins);
            for(int n=0;n<3;n++) {
                if(n>=entries.size()) {
                    view.setViewVisibility(TITLES[n],View.GONE);
                    view.setViewVisibility(BARS[n],View.GONE);
                    continue;
                }
                view.setViewVisibility(TITLES[n],View.VISIBLE);
                view.setViewVisibility(BARS[n],View.VISIBLE);
                String doc=entries.get(n);
                String name=PdfRecentHistory.name(c,doc);
                if(name==null || name.isEmpty()) name=Uri.parse(doc).getLastPathSegment();
                int percent=PdfReadingProgress.percent(c,doc);
                view.setTextViewText(TITLES[n],name+"  ·  "+percent+"%");
                view.setProgressBar(BARS[n],100,percent,false);
                view.setOnClickPendingIntent(TITLES[n],open(c,reader(c,doc),id*4+n+1));
            }
            if(entries.isEmpty()) {
                view.setViewVisibility(TITLES[0],View.VISIBLE);
                view.setTextViewText(TITLES[0],c.getString(pins?R.string.widget_pin_hint:R.string.widget_empty));
                view.setOnClickPendingIntent(TITLES[0],open(c,library(c,"Library"),id*4+1));
            }
        } else {
            view.setViewVisibility(R.id.widget_rows,View.GONE);
        }
        manager.updateAppWidget(id,view);
    }
    static void update(Context c) {
        try {
            Context app=c.getApplicationContext();
            AppWidgetManager manager=AppWidgetManager.getInstance(app);
            for(Continue provider:new Continue[]{new Continue(),new Pins()}) {
                int[] ids=manager.getAppWidgetIds(new ComponentName(app,provider.getClass()));
                if(ids.length>0) provider.onUpdate(app,manager,ids);
            }
        } catch(RuntimeException ignored) { }
    }
    public static final class ResumeTile extends TileService {
        @Override public void onClick() {
            super.onClick();
            Runnable launch=()->{
                try {
                    List<String> recent=books(this,false);
                    Intent i=reader(this,recent.isEmpty()?null:recent.get(0));
                    if(Build.VERSION.SDK_INT>=34) startActivityAndCollapse(open(this,i,-2));
                    else startActivityAndCollapse(i);
                } catch(RuntimeException e) { PdfDiagnostics.failure(this,"Resume",e); }
            };
            if(isLocked()) unlockAndRun(launch); else launch.run();
        }
    }
}
