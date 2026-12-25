package com.study.pwjarvis;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.ColorMatrixColorFilter;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.*;
import java.util.Calendar;

/** Reading preferences are independent of toolbar placement and PDF content. */
final class PdfReadingOptions {
    private final PdfActivity host;
    private final SharedPreferences prefs;
    private final String themeKey;
    private final int pad;
    private final Runnable apply;
    private LinearLayout panel;

    PdfReadingOptions(PdfActivity host,String id,Runnable apply) {
        this.host=host;
        this.apply=apply;
        prefs=host.getSharedPreferences("pdf_comfort",Context.MODE_PRIVATE);
        themeKey="theme:"+PdfCovers.digest(id);
        pad=Math.round(12*host.getResources().getDisplayMetrics().density);
    }

    boolean enabled(String key) {
        try { return prefs.getBoolean(key,false); }
        catch(ClassCastException e) { return false; }
    }

    int value(String key,int fallback,int limit) {
        try { return Math.min(limit,Math.max(0,prefs.getInt(key,fallback))); }
        catch(ClassCastException e) { return fallback; }
    }

    int theme() { return value(themeKey,PdfReaderSettings.theme(host),3); }
    void theme(int index) {
        if(index>=0 && index<4) prefs.edit().putInt(themeKey,index).apply();
        else prefs.edit().remove(themeKey).apply();
    }
    static boolean moved(Context app,String from,String to) {
        if(app==null || from==null || from.isEmpty() || to==null || to.isEmpty()) return false;
        if(from.equals(to)) return true;
        try {
            SharedPreferences p=app.getSharedPreferences("pdf_comfort",Context.MODE_PRIVATE);
            String source="theme:"+PdfCovers.digest(from), target="theme:"+PdfCovers.digest(to);
            if(!p.contains(source)) return true;
            if(p.contains(target)) return false;
            int value=p.getInt(source,0);
            return p.edit().putInt(target,value).remove(source).commit();
        } catch(RuntimeException unavailable) {
            android.util.Log.w("TweakPdfOptions","Could not migrate reading options",unavailable);
            return false;
        }
    }

    void brightness() {
        WindowManager.LayoutParams p=host.getWindow().getAttributes();
        int level=value("brightness",0,100);
        p.screenBrightness=level==0 ? WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE : Math.max(.04f,level/100f);
        host.getWindow().setAttributes(p);
    }

    ColorMatrixColorFilter filter(int theme) {
        float strength=theme==3?1f+value("contrast",45,100)/65f:1f;
        float[] red={1,0,0}, green={0,1,0}, blue={0,0,1};
        if(theme==1) {
            red=new float[]{.36f,.60f,.10f};
            green=new float[]{.30f,.55f,.09f};
            blue=new float[]{.23f,.43f,.08f};
        }
        int hour=Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        float warm=enabled("night") && hour>=7 && hour<20 ? 0 : value("warm",0,100)/100f;
        int tint=0xffffffff;
        try { tint=prefs.getInt("paper",0xffffffff); } catch(ClassCastException ignored) { }
        float r=Color.red(tint)/255f,g=Color.green(tint)/255f*(1-.13f*warm),b=Color.blue(tint)/255f*(1-.44f*warm);
        if(theme==0 && warm==0 && tint==Color.WHITE) return null;
        float bias=theme==2?255:128*(1-strength);
        if(theme==2) strength=-1;
        float[] m=new float[20];
        float[][] rows={red,green,blue};
        float[] gains={r,g,b};
        for(int i=0;i<3;i++) {
            for(int k=0;k<3;k++) m[5*i+k]=rows[i][k]*strength*gains[i];
            m[5*i+4]=bias*gains[i];
        }
        m[18]=1;
        return new ColorMatrixColorFilter(m);
    }

    private TextView label(String text) {
        TextView view=new TextView(host);
        view.setText(text);
        view.setTextColor(0xffe6edf6);
        view.setTextSize(15);
        view.setPadding(0,pad,0,0);
        view.setTextDirection(android.view.View.TEXT_DIRECTION_LOCALE);
        panel.addView(view,-1,-2);
        return view;
    }

    private void slider(String title,String key,int initial,int max) {
        int level=value(key,initial,max);
        TextView label=label(title+"  ·  "+level);
        SeekBar bar=new SeekBar(host);
        bar.setMax(max);
        bar.setProgress(level);
        bar.setMinimumHeight(4*pad);
        bar.setContentDescription(title);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar seek,int progress,boolean user) {
                if(!user) return;
                label.setText(title+"  ·  "+progress);
                prefs.edit().putInt(key,progress).apply();
                apply.run();
            }
            public void onStartTrackingTouch(SeekBar seek) { }
            public void onStopTrackingTouch(SeekBar seek) { }
        });
        panel.addView(bar,-1,-2);
    }

    private void toggle(String title,String key) {
        CheckBox box=new CheckBox(host);
        box.setText(title);
        box.setTextSize(15);
        box.setTextColor(Color.WHITE);
        box.setMinHeight(4*pad);
        box.setChecked(key.equals("awake")?PdfReaderSettings.keepAwake(host):
                key.equals("edges")?PdfReaderSettings.tapEdges(host):enabled(key));
        box.setOnCheckedChangeListener((v,yes)->{
            if(key.equals("awake")) PdfReaderSettings.setKeepAwake(host,yes);
            else if(key.equals("edges")) PdfReaderSettings.setTapEdges(host,yes);
            else prefs.edit().putBoolean(key,yes).apply();
            apply.run();
        });
        panel.addView(box,-1,-2);
    }

    void show() {
        ScrollView scroll=new ScrollView(host);
        panel=new LinearLayout(host);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(2*pad,0,2*pad,pad);
        scroll.addView(panel);
        slider("Brightness (0 follows system)","brightness",0,100);
        slider("Warm tint","warm",0,100);
        toggle("Warm tint only from 8 pm to 7 am","night");
        slider("High contrast theme strength","contrast",45,100);
        label("Paper tint · #RRGGBB");
        LinearLayout row=new LinearLayout(host);
        row.setGravity(Gravity.CENTER_VERTICAL);
        EditText color=new EditText(host);
        color.setSingleLine(true);
        color.setHint("#FFFFFF");
        try { color.setText(String.format(java.util.Locale.ROOT,"#%06X",prefs.getInt("paper",Color.WHITE)&0xffffff)); }
        catch(ClassCastException ignored) { }
        row.addView(color,new LinearLayout.LayoutParams(0,-2,1));
        Button use=new Button(host);
        use.setText("Apply");
        use.setAllCaps(false);
        use.setOnClickListener(v->{
            String text=color.getText().toString().trim();
            if(!text.matches("#[0-9a-fA-F]{6}")) { color.setError("Use #RRGGBB"); return; }
            prefs.edit().putInt("paper",Color.parseColor(text)).apply();
            apply.run();
        });
        row.addView(use);
        panel.addView(row);
        toggle("Keep screen on","awake");
        toggle("Reading ruler","ruler");
        slider("Ruler height (%)","line",50,100);
        toggle("Turn pages with volume keys","volume");
        toggle("Tap left and right edges to turn","edges");
        toggle("Lock horizontal drift on vertical drags","lock");
        toggle("Crop white margins","crop");
        toggle("Two pages in landscape or tablet view","spread");
        slider("Auto-scroll speed","speed",35,100);
        new AlertDialog.Builder(host).setTitle("Reading comfort").setView(scroll)
                .setNegativeButton("Reset", (d,n)->{
                    SharedPreferences.Editor edit=prefs.edit();
                    for(String key:new String[]{"brightness","warm","night","contrast","paper","ruler","line",
                            "volume","lock","crop","spread","speed",themeKey}) edit.remove(key);
                    edit.apply();
                    apply.run();
                }).setPositiveButton("Done",null).show();
    }
}
