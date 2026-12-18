package com.study.pwjarvis;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.widget.Toast;
import androidx.core.content.FileProvider;
import androidx.print.PrintHelper;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

final class PdfPageOutput {
    private static void launch(Activity host,Intent intent,String name) {
        try { host.startActivity(Intent.createChooser(intent,name)); }
        catch(RuntimeException unavailable) { Toast.makeText(host,"No compatible app found",Toast.LENGTH_SHORT).show(); }
    }

    static void share(Activity host,Bitmap snapshot,int index) {
        if(snapshot==null) return;
        android.content.Context app=host.getApplicationContext();
        java.lang.ref.WeakReference<Activity> owner=new java.lang.ref.WeakReference<>(host);
        new Thread(()->{
            Uri uri=null;
            try {
                File folder=new File(app.getCacheDir(),"shared-pages");
                if(!folder.isDirectory() && !folder.mkdirs()) throw new IOException();
                File[] old=folder.listFiles();
                if(old!=null) for(File file:old) {
                    if(file.lastModified()<System.currentTimeMillis()-86400000L) file.delete();
                }
                File target=File.createTempFile("page-"+(index+1)+"-", ".png", folder);
                try(FileOutputStream out=new FileOutputStream(target)) {
                    if(!snapshot.compress(Bitmap.CompressFormat.PNG,100,out)) throw new IOException();
                }
                uri=FileProvider.getUriForFile(app,app.getPackageName()+".provider",target);
            } catch(Exception | OutOfMemoryError failure) { PdfDiagnostics.failure(app,"Share",failure); }
            final Uri result=uri;
            new android.os.Handler(android.os.Looper.getMainLooper()).post(()->{
                Activity a=owner.get();
                if(a==null || a.isFinishing() || a.isDestroyed()) return;
                if(result==null) { Toast.makeText(a,"Unable to save page image",Toast.LENGTH_SHORT).show(); return; }
                Intent share=new Intent(Intent.ACTION_SEND).setType("image/png")
                    .putExtra(Intent.EXTRA_STREAM,result).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                share.setClipData(ClipData.newRawUri("Page image",result));
                launch(a,share,"Share page as PNG");
            });
        },"page-png").start();
    }

    static void print(Activity host,Bitmap snapshot,int index) {
        if(snapshot==null) return;
        try {
            PrintHelper printer=new PrintHelper(host);
            printer.setScaleMode(PrintHelper.SCALE_MODE_FIT);
            printer.printBitmap("TWEAK page "+(index+1),snapshot);
        } catch(RuntimeException | OutOfMemoryError e) {
            Toast.makeText(host,"Printing unavailable",Toast.LENGTH_SHORT).show();
        }
    }

    static void feedback(Activity host,int page) {
        String details="TWEAK · page "+(page+1)+" · Android "+android.os.Build.VERSION.SDK_INT
                +"\nWhat happened?\n\nSteps to reproduce\n";
        launch(host,new Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT,"Report a PDF problem").putExtra(Intent.EXTRA_TEXT,details),
                "Choose where to send feedback");
    }
}
