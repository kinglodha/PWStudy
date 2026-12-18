package com.study.pwjarvis;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.widget.*;
import java.text.BreakIterator;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Selectable text and resumable sentence playback. No background network requests. */
final class PdfTextReader {
    private final Activity host;
    private TextToSpeech engine;
    private boolean ready, playing, closed;
    private int offset, token, chunkEnd;
    private String body="";
    private Button play;
    private float rate=1;
    private TextView state;

    PdfTextReader(Activity host) { this.host=host; }
    static CharSequence hits(String text,String query) {
        if(query==null || query.trim().isEmpty()) return text;
        SpannableString result=new SpannableString(text);
        Matcher matches=Pattern.compile(Pattern.quote(query),Pattern.CASE_INSENSITIVE|Pattern.UNICODE_CASE).matcher(text);
        for(int i=0;i<500 && matches.find();i++) {
            result.setSpan(new BackgroundColorSpan(0xffffd66b),matches.start(),matches.end(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            result.setSpan(new ForegroundColorSpan(0xff131924),matches.start(),matches.end(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return result;
    }
    void show(String text,int page,String find,boolean speak) {
        if(closed || host.isDestroyed() || host.isFinishing()) return;
        if(text.trim().isEmpty()) {
            Toast.makeText(host,"No embedded text. Run Offline OCR on this page first.",Toast.LENGTH_LONG).show();
            return;
        }
        stop();
        offset=0; body=text;
        LinearLayout box=new LinearLayout(host);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18),dp(4),dp(18),dp(8));
        TextView output=new TextView(host);
        output.setText(hits(text,find));
        output.setTextColor(0xfff1f5f9);
        output.setTextSize(19);
        output.setTextIsSelectable(true);
        output.setLineSpacing(dp(3),1.14f);
        output.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        ScrollView scroll=new ScrollView(host);
        scroll.addView(output);
        box.addView(scroll,-1,Math.min(dp(340),host.getResources().getDisplayMetrics().heightPixels*4/10));
        state=new TextView(host);
        state.setPadding(0,dp(8),0,dp(4));
        state.setText("Long press to select text");
        box.addView(state);
        LinearLayout controls=new LinearLayout(host);
        HorizontalScrollView row=new HorizontalScrollView(host);
        row.addView(controls); box.addView(row);
        play=button(controls,"Play",()->{if(playing) stop(); else start();});
        button(controls,"A−",()->font(output,-2));
        button(controls,"A+",()->font(output,2));
        button(controls,"Restart",()->{stop();offset=0;start();});
        button(controls,"Use selection",()->process(output));
        TextView speed=new TextView(host);
        box.addView(speed);
        SeekBar slider=new SeekBar(host);
        slider.setMax(25);
        slider.setProgress(Math.round((rate-.75f)*20));
        slider.setContentDescription("Read aloud speed");
        slider.setMinimumHeight(dp(48));
        speed.setText(String.format(Locale.getDefault(),"Speed  %.2f×",rate));
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar bar,int n,boolean user) {
                rate=.75f+n*.05f;
                speed.setText(String.format(Locale.getDefault(),"Speed  %.2f×",rate));
            }
            public void onStartTrackingTouch(SeekBar bar) { }
            public void onStopTrackingTouch(SeekBar bar) { if(playing) { stop();start(); } }
        });
        box.addView(slider);
        AlertDialog dialog=new AlertDialog.Builder(host).setTitle("Text · page "+(page+1))
                .setView(box).setNegativeButton("Close",null).create();
        dialog.setOnDismissListener(d->stop());
        dialog.show();
        if(speak) start();
    }
    private void font(TextView text,int change) {
        float old=text.getTextSize()/text.getResources().getDisplayMetrics().scaledDensity;
        text.setTextSize(Math.min(42,Math.max(12,old+change)));
    }
    private void process(TextView text) {
        int a=text.getSelectionStart(),b=text.getSelectionEnd();
        if(a<0 || b<0 || a==b) {
            Toast.makeText(host,"Long press and select the text first",Toast.LENGTH_SHORT).show();
            return;
        }
        String selection=body.substring(Math.min(a,b),Math.max(a,b));
        Intent action=new Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain")
            .putExtra(Intent.EXTRA_PROCESS_TEXT,selection).putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY,true);
        try { host.startActivity(Intent.createChooser(action,"Dictionary or translation app")); }
        catch(RuntimeException missing) { Toast.makeText(host,"No text tools installed",Toast.LENGTH_SHORT).show(); }
    }
    private int dp(int n) { return Math.round(host.getResources().getDisplayMetrics().density*n); }
    private Button button(LinearLayout bar,String name,Runnable action) {
        Button b=new Button(host);
        b.setAllCaps(false); b.setText(name); b.setMinimumHeight(dp(48));
        b.setOnClickListener(v->action.run()); bar.addView(b);
        return b;
    }
    private void start() {
        if(closed || playing) return;
        if(offset>=body.length()) offset=0;
        playing=true; play.setText("Pause");
        if(engine==null) {
            engine=new TextToSpeech(host.getApplicationContext(),code->host.runOnUiThread(()->{
                if(closed) return;
                ready=code==TextToSpeech.SUCCESS;
                if(!ready) { failed(); return; }
                engine.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    public void onStart(String id) { }
                    public void onDone(String id) {
                        host.runOnUiThread(()->{
                            if(!current(id)) return;
                            offset=chunkEnd;
                            if(offset<body.length()) next();
                            else {stop();play.setText("Replay");state.setText("Page complete");}
                        });
                    }
                    @Override public void onRangeStart(String id,int from,int to,int frame) {
                        host.runOnUiThread(()->{
                            if(current(id)) offset=chunkStart+from;
                        });
                    }
                    public void onError(String id) { host.runOnUiThread(()->{ if(current(id)) failed(); }); }
                });
                if(playing) next();
            }));
        } else if(ready) next();
        else state.setText("Starting voice…");
    }

    private int chunkStart;
    private boolean current(String id) { return !closed && playing && String.valueOf(token).equals(id); }
    private void next() {
        if(!playing || closed) return;
        Locale lang=Pattern.compile("[ऀ-ॿ]").matcher(body).find()?new Locale("hi","IN"):Locale.ENGLISH;
        if(engine.setLanguage(lang)<0 && engine.setLanguage(Locale.getDefault())<0) { failed(); return; }
        engine.setSpeechRate(rate);
        chunkStart=offset;
        String part=body.substring(offset,Math.min(body.length(),offset+300));
        BreakIterator sentences=BreakIterator.getSentenceInstance(lang);
        sentences.setText(part);
        int end=sentences.next();
        if(end<1 || end==part.length() && offset+end<body.length()) {
            end=part.lastIndexOf(' ');
            if(end<=0) end=part.length();
        }
        chunkEnd=offset+end;
        if(chunkEnd<body.length() && Character.isLowSurrogate(body.charAt(chunkEnd))) chunkEnd++;
        state.setText("Reading · "+(offset*100L/body.length())+"%");
        int result=engine.speak(body.substring(offset,chunkEnd),TextToSpeech.QUEUE_FLUSH,null,String.valueOf(++token));
        if(result==TextToSpeech.ERROR) failed();
    }
    private void failed() {
        stop();
        if(engine!=null) engine.shutdown();
        ready=false; engine=null;
        state.setText("Voice unavailable. Check installed speech languages.");
    }
    void stop() {
        playing=false; token++;
        if(engine!=null) engine.stop();
        if(play!=null) play.setText(offset>0?"Resume":"Play");
        if(state!=null) state.setText("Paused");
    }
    void close() { closed=true;stop();if(engine!=null) engine.shutdown(); }
}
