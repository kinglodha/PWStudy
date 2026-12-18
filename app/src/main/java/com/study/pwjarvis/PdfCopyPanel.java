package com.study.pwjarvis;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.widget.*;
import java.util.*;
import java.util.concurrent.ExecutorService;

/** System pickers mediate every source and destination. Never persist passwords. */
final class PdfCopyPanel {
    private static final int CHOOSE_IMAGES=830,CHOOSE_LOCKED=831,SAVE_COPY=832;
    private static final int IMAGES=7,PROTECT=8,UNLOCK=9;
    private final Activity host;
    private final ExecutorService io;
    private final Context app;
    private String id, watermark="";
    private int mode=-1;
    private ArrayList<Uri> images=new ArrayList<>();
    private boolean busy;

    PdfCopyPanel(Activity host,ExecutorService io,Bundle saved) {
        this.host=host; this.io=io; app=host.getApplicationContext();
        if(saved!=null) {
            id=saved.getString("copy_id");
            mode=saved.getInt("copy_mode",-1);
            watermark=saved.getString("copy_stamp","");
            ArrayList<Uri> chosen=saved.getParcelableArrayList("copy_photos");
            if(chosen!=null) images=chosen;
        }
    }
    void saveState(Bundle state) {
        state.putString("copy_id",id); state.putString("copy_stamp",watermark);
        state.putInt("copy_mode",mode); state.putParcelableArrayList("copy_photos",images);
    }
    private boolean active() {return !host.isFinishing() && !host.isDestroyed();}
    private void say(String msg) { Toast.makeText(app,msg,Toast.LENGTH_LONG).show(); }
    void images() { pick(true); }
    void unlock() { pick(false); }
    private void pick(boolean photos) {
        if(busy) {say("Finish the current export first");return;}
        Intent input=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(photos?"image/*":"application/pdf").putExtra(Intent.EXTRA_ALLOW_MULTIPLE,photos);
        try {host.startActivityForResult(input,photos?CHOOSE_IMAGES:CHOOSE_LOCKED);}
        catch(RuntimeException error) {say("No file picker available");}
    }
    void show(String source) {
        if(busy) {say("Finish the current export first");return;}
        id=source;
        String[] options={"Compress · low quality","Compress · medium quality","Compress · high quality",
                "Flatten annotations","Add watermark","Number pages","Remove blank pages","Images to PDF",
                "Password protect a copy","Unlock another PDF"};
        new AlertDialog.Builder(host).setTitle("Save a new PDF").setItems(options,(d,n)->{
            mode=n;
            if(mode==IMAGES) {images();return;}
            if(mode==UNLOCK) {unlock();return;}
            if(mode==PROTECT) {destination();return;}
            if(mode<=PdfCopyTools.HIGH) {estimate();return;}
            if(mode==PdfCopyTools.WATERMARK) {
                EditText mark=new EditText(host);mark.setHint("Watermark text");mark.setSingleLine();
                new AlertDialog.Builder(host).setTitle("Watermark").setView(mark).setPositiveButton("Next",(dialog,i)->{
                    watermark=mark.getText().toString().trim();
                    if(watermark.isEmpty() || watermark.length()>120) say("Use 1 to 120 characters");
                    else confirm("");
                }).setNegativeButton("Cancel",null).show();
            } else confirm("");
        }).setNegativeButton("Cancel",null).show();
    }

    void gallery(String source,int page,int count) {
        if(busy) {say("Finish the current export first");return;}
        EditText range=new EditText(host);
        range.setHint("1-10, 15, 22-30");
        range.setText(String.valueOf(page+1));
        range.setSelectAllOnFocus(true);
        new AlertDialog.Builder(host).setTitle("Export pages · "+count+" total")
                .setMessage("Choose up to 100 pages. Original pages without app markup will be visible in Pictures/TWEAK.")
                .setView(range).setNegativeButton("Cancel",null)
                .setPositiveButton("Save PNG",(dialog,i)->savePictures(source,range.getText().toString(),true))
                .setNeutralButton("Save JPG",(dialog,i)->savePictures(source,range.getText().toString(),false)).show();
    }
    private void savePictures(String source,String range,boolean png) {
        busy=true;
        say("Saving pages to Pictures/TWEAK…");
        io.execute(()->{
            String result;
            try {
                int done=PdfGallery.export(app,source,range,png).size();
                result="Saved "+done+" images in Pictures/TWEAK";
            } catch(IllegalArgumentException error) {
                result="Choose 1 to 100 pages using numbers, commas and ranges.";
            } catch(Exception | OutOfMemoryError error) {
                PdfDiagnostics.failure(app,"Pictures",error);
                result="Export interrupted. Check gallery and free space. Completed pages stay saved.";
            }
            final String message=result;
            host.runOnUiThread(()->{busy=false;say(message);});
        });
    }
    private void estimate() {
        busy=true;
        say("Estimating size from sample pages…");
        final int level=mode; final String source=id;
        io.execute(()->{
            long estimate;
            try { estimate=PdfCopyTools.estimate(app,source,level); }
            catch(Exception | OutOfMemoryError unavailable) {estimate=0;}
            final long size=estimate;
            host.runOnUiThread(()->{
                busy=false;
                if(!active()) return;
                confirm(size<=0?"Size estimate unavailable. ":String.format(Locale.getDefault(),
                        "Estimate from sample pages  %.1f MB. Actual size can vary. ",size/1048576f));
            });
        });
    }
    private void confirm(String details) {
        String special=mode==PdfCopyTools.BLANK?"Pages that appear completely white will be omitted. Review the copy. ":
                mode==PdfCopyTools.FLATTEN?"Drawings and note icons are included. Note text stays in the app. ":
                "Saved app annotations stay with the original. ";
        new AlertDialog.Builder(host).setTitle("Create an image-based copy?")
                .setMessage(details+special+"The new PDF will lose selectable text, forms and links. The original stays unchanged.")
                .setPositiveButton("Save as copy",(dialog,i)->destination()).setNegativeButton("Cancel",null).show();
    }
    private void destination() {
        try {
            host.startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                    .setType("application/pdf").addCategory(Intent.CATEGORY_OPENABLE)
                    .putExtra(Intent.EXTRA_TITLE,"TWEAK-copy-"+System.currentTimeMillis()+".pdf"),SAVE_COPY);
        } catch(RuntimeException unavailable) {say("No file picker available");}
    }
    boolean result(int request,int result,Intent data) {
        if(request<CHOOSE_IMAGES || request>SAVE_COPY) return false;
        if(result!=Activity.RESULT_OK || data==null) return true;
        try {
            if(request==CHOOSE_IMAGES) {
                images.clear();
                ClipData clip=data.getClipData();
                if(clip!=null && clip.getItemCount()<=100) {
                    for(int i=0;i<clip.getItemCount();i++) images.add(clip.getItemAt(i).getUri());
                } else if(clip==null) images.add(data.getData());
                if(images.isEmpty()) throw new IllegalArgumentException();
                for(Uri uri:images) if(uri==null || !"content".equals(uri.getScheme())) throw new IllegalArgumentException();
                mode=IMAGES; destination();
            } else {
                Uri uri=data.getData();
                if(uri==null || !"content".equals(uri.getScheme())) throw new IllegalArgumentException();
                if(request==CHOOSE_LOCKED) {
                    id=uri.toString(); mode=UNLOCK; destination();
                } else if(mode==UNLOCK || mode==PROTECT) password(uri);
                else if(mode>=0 && mode<=IMAGES) export(uri,"");
            }
        } catch(RuntimeException invalid) {say("Choose a valid PDF or up to 100 images");}
        return true;
    }
    private void password(Uri destination) {
        LinearLayout form=new LinearLayout(host); form.setOrientation(LinearLayout.VERTICAL);
        EditText first=new EditText(host),repeat=new EditText(host);
        for(EditText input:new EditText[]{first,repeat}) {
            input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
            input.setSaveEnabled(false);
            if(android.os.Build.VERSION.SDK_INT>=26) input.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO);
        }
        first.setHint(mode==PROTECT?"New password":"Owner password"); repeat.setHint("Repeat password");
        form.addView(first); if(mode==PROTECT) form.addView(repeat);
        AlertDialog dialog=new AlertDialog.Builder(host).setTitle(mode==PROTECT?"Protect a copy":"Unlock a copy")
            .setView(form).setPositiveButton("Save",null).setNegativeButton("Cancel",null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String pass=first.getText().toString();
            if(pass.isEmpty() || mode==PROTECT && (pass.length()<8 || !pass.contentEquals(repeat.getText()))) {
                first.setError(mode==PROTECT?"Match both entries and use at least 8 characters":"Enter the owner password");
                return;
            }
            first.getText().clear(); repeat.getText().clear(); dialog.dismiss(); export(destination,pass);
        });
    }
    private void export(Uri target,String password) {
        if(busy) return;
        busy=true;
        int action=mode; String source=id,stamp=watermark;
        List<Uri> photos=new ArrayList<>(images);
        images.clear();
        say("Creating a copy…");
        io.execute(()->{
            String message;
            try {
                int count=0;
                if(action==IMAGES) PdfCopyTools.images(app,photos,target);
                else if(action==PROTECT || action==UNLOCK) PdfCopyTools.protect(app,source,target,password,action==UNLOCK);
                else count=PdfCopyTools.convert(app,source,action,stamp,target);
                message="Verified new PDF"+(count>0?" · "+count+" pages":"");
            } catch(Exception | OutOfMemoryError | LinkageError failure) {
                PdfDiagnostics.failure(app,"Export",failure);
                message="Copy could not be verified. Check file access, storage and password. Keep the original.";
            }
            final String status=message;
            host.runOnUiThread(()->{busy=false;say(status);});
        });
    }
}
