package com.study.pwjarvis;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/** Only publish a gallery image after a successful encode and image size check. */
final class PdfGallery {
    static List<Uri> export(Context app,String source,String range,boolean png) throws IOException {
        if(Build.VERSION.SDK_INT<29) throw new IOException("Requires scoped gallery storage");
        List<Uri> saved=new ArrayList<>();
        try(ParcelFileDescriptor fd=PdfCovers.open(app,source); PdfRenderer pdf=new PdfRenderer(fd)) {
            List<PdfPagePlan> pages=PdfPagePlan.parse(range,pdf.getPageCount());
            if(pages.size()>100 || range.indexOf('@')>=0) throw new IllegalArgumentException();
            long timestamp=System.currentTimeMillis();
            for(PdfPagePlan selected:pages) {
                if(Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                if(app.getCacheDir().getUsableSpace()<(24L<<20)) throw new IOException("Low storage");
                try(PdfRenderer.Page page=pdf.openPage(selected.index)) {
                    Bitmap bitmap=PdfCopyTools.render(page,1800);
                    try {
                        String name="TWEAK-"+timestamp+"-"+(saved.size()+1)+"-page-"+(selected.index+1);
                        saved.add(save(app.getContentResolver(),bitmap,name,png));
                    } finally {bitmap.recycle();}
                }
            }
        }
        return saved;
    }
    private static Uri save(ContentResolver resolver,Bitmap bitmap,String name,boolean png) throws IOException {
        ContentValues values=new ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME,name+(png?".png":".jpg"));
        values.put(MediaStore.Images.Media.MIME_TYPE,png?"image/png":"image/jpeg");
        values.put(MediaStore.Images.Media.RELATIVE_PATH,Environment.DIRECTORY_PICTURES+"/TWEAK");
        values.put(MediaStore.Images.Media.IS_PENDING,1);
        Uri uri=resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values);
        if(uri==null) throw new IOException("Cannot create image");
        boolean ready=false;
        try {
            try(OutputStream output=resolver.openOutputStream(uri,"w")) {
                if(output==null || !bitmap.compress(png?Bitmap.CompressFormat.PNG:Bitmap.CompressFormat.JPEG,94,output))
                    throw new IOException("Image encoding failed");
            }
            BitmapFactory.Options bounds=new BitmapFactory.Options();
            bounds.inJustDecodeBounds=true;
            try(InputStream input=resolver.openInputStream(uri)) {
                BitmapFactory.decodeStream(input,null,bounds);
            }
            if(bounds.outWidth!=bitmap.getWidth() || bounds.outHeight!=bitmap.getHeight())
                throw new IOException("Could not verify gallery image");
            values.clear();
            values.put(MediaStore.Images.Media.IS_PENDING,0);
            if(resolver.update(uri,values,null,null)!=1) throw new IOException("Gallery unavailable");
            ready=true;
            return uri;
        } finally {
            if(!ready) resolver.delete(uri,null,null);
        }
    }
}
