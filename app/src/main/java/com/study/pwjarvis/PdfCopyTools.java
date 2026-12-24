package com.study.pwjarvis;

import android.content.Context;
import android.graphics.*;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.io.MemoryUsageSetting;
import com.tom_roush.pdfbox.pdmodel.*;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.pdmodel.encryption.*;
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory;
import java.io.*;
import java.util.*;

/** Operations run on a worker. Originals stay read-only. Validate private files before publishing. */
final class PdfCopyTools {
    static final int LOW=0, MEDIUM=1, HIGH=2, FLATTEN=3, WATERMARK=4, NUMBER=5, BLANK=6;
    private static final int[] WIDTH={800,1250,1800};
    private static final int[] QUALITY={52,75,90};

    private static void checkDestination(String source,Uri dest) throws IOException {
        if(source==null || source.isEmpty() || dest==null || !"content".equals(dest.getScheme()))
            throw new IOException("Choose a new PDF");
        String sourceIdentity=PdfMerge.identity(PdfCovers.uri(source));
        String destinationIdentity=PdfMerge.identity(dest);
        if(sourceIdentity==null || destinationIdentity==null || sourceIdentity.equals(destinationIdentity))
            throw new IOException("Cannot verify a different output PDF");
    }

    private static void append(PDDocument output,Bitmap bitmap,float width,float height,int quality) throws IOException {
        PDPage page=new PDPage(new PDRectangle(width,height));
        output.addPage(page);
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        if(!bitmap.compress(Bitmap.CompressFormat.JPEG,quality,bytes)) throw new IOException("Image encoding failed");
        try(PDPageContentStream content=new PDPageContentStream(output,page)) {
            content.drawImage(JPEGFactory.createFromByteArray(output,bytes.toByteArray()),0,0,width,height);
        }
    }

    private static void verify(File file,MemoryUsageSetting memory,int pages,String password,boolean secure) throws IOException {
        try(PDDocument check=PDDocument.load(file,password,memory)) {
            if(pages<1 || check.getNumberOfPages()!=pages || check.isEncrypted()!=secure)
                throw new IOException("Could not verify output");
        }
    }

    static void protect(Context c,String id,Uri destination,String password,boolean unlock) throws IOException {
        if(password==null || password.isEmpty() || password.getBytes("UTF-8").length>127)
            throw new IOException("Invalid password length");
        checkDestination(id,destination);
        PdfMerge.checkSpace(c,PdfMerge.size(c,id,0));
        PDFBoxResourceLoader.init(c);
        MemoryUsageSetting memory=MemoryUsageSetting.setupTempFileOnly().setTempDir(c.getCacheDir());
        File temp=File.createTempFile("protected-",".pdf",c.getCacheDir());
        try {
            int count;
            try(InputStream in=c.getContentResolver().openInputStream(PdfCovers.uri(id));
                PDDocument pdf=PDDocument.load(in,unlock?password:"",memory)) {
                count=pdf.getNumberOfPages();
                if(!pdf.getCurrentAccessPermission().isOwnerPermission()) throw new IOException("Owner password required");
                if(unlock) {
                    if(!pdf.isEncrypted()) throw new IOException("This PDF is already unlocked");
                    pdf.setAllSecurityToBeRemoved(true);
                } else {
                    if(pdf.isEncrypted()) throw new IOException("Unlock with the owner password first");
                    StandardProtectionPolicy policy=new StandardProtectionPolicy(password,password,new AccessPermission());
                    policy.setEncryptionKeyLength(256);
                    policy.setPreferAES(true);
                    pdf.protect(policy);
                }
                pdf.save(temp);
            }
            verify(temp,memory,count,unlock?"":password,!unlock);
            PdfMerge.publish(c,temp,destination);
        } finally { temp.delete(); }
    }

    static Bitmap render(PdfRenderer.Page page,int width) {
        float scale=Math.min(width/(float)page.getWidth(),2600f/page.getHeight());
        Bitmap bitmap=Bitmap.createBitmap(Math.max(1,Math.round(page.getWidth()*scale)),
                Math.max(1,Math.round(page.getHeight()*scale)),Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(Color.WHITE);
        page.render(bitmap,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
        return bitmap;
    }
    static long estimate(Context app,String id,int quality) throws IOException {
        try(ParcelFileDescriptor fd=PdfCovers.open(app,id);PdfRenderer renderer=new PdfRenderer(fd)) {
            int count=renderer.getPageCount(),samples=Math.min(3,count);
            long bytes=0;
            for(int i=0;i<samples;i++) {
                int n=i*(count-1)/Math.max(1,samples-1);
                try(PdfRenderer.Page page=renderer.openPage(n)) {
                    Bitmap bitmap=render(page,WIDTH[quality]);
                    try {
                        ByteArrayOutputStream preview=new ByteArrayOutputStream();
                        bitmap.compress(Bitmap.CompressFormat.JPEG,QUALITY[quality],preview);
                        bytes+=preview.size()+1500L;
                    } finally {bitmap.recycle();}
                }
            }
            return count*bytes/Math.max(1,samples);
        }
    }

    private static boolean empty(Bitmap image) {
        int[] row=new int[image.getWidth()];
        for(int y=0;y<image.getHeight();y++) {
            image.getPixels(row,0,row.length,0,y,row.length,1);
            for(int c:row) if(Color.red(c)<250 || Color.green(c)<250 || Color.blue(c)<250) return false;
        }
        return true;
    }

    static int convert(Context c,String id,int mode,String text,Uri dest) throws Exception {
        checkDestination(id,dest);
        PdfMerge.checkSpace(c,PdfMerge.size(c,id,0));
        PDFBoxResourceLoader.init(c);
        int quality=mode<=HIGH?mode:HIGH;
        MemoryUsageSetting memory=MemoryUsageSetting.setupTempFileOnly().setTempDir(c.getCacheDir());
        File temp=File.createTempFile("pages-",".pdf",c.getCacheDir());
        try {
            int total;
            try(ParcelFileDescriptor fd=PdfCovers.open(c,id); PdfRenderer renderer=new PdfRenderer(fd);
                PDDocument output=new PDDocument(memory)) {
                for(int i=0;i<renderer.getPageCount();i++) {
                    if(Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                    if(c.getCacheDir().getUsableSpace()<8388608L) throw new IOException("Low storage");
                    try(PdfRenderer.Page page=renderer.openPage(i)) {
                        Bitmap bitmap=render(page,WIDTH[quality]);
                        try {
                            int w=bitmap.getWidth(),h=bitmap.getHeight();
                            if(mode==BLANK && empty(bitmap) && PdfInk.read(c,id,i).isEmpty()) continue;
                            Canvas canvas=new Canvas(bitmap);
                            if(mode==FLATTEN) PdfInk.draw(canvas,PdfInk.read(c,id,i),w,h);
                            if(mode==WATERMARK || mode==NUMBER) {
                                Paint ink=new Paint(Paint.ANTI_ALIAS_FLAG);
                                ink.setTextAlign(Paint.Align.CENTER);
                                if(mode==WATERMARK) {
                                    ink.setTextSize(w*.07f);
                                    ink.setTextSize(Math.min(ink.getTextSize(),ink.getTextSize()*w*.90f/Math.max(1f,ink.measureText(text))));
                                    ink.setColor(0x62496988);
                                    canvas.rotate(-30,w*.5f,h*.5f);
                                    canvas.drawText(text,w*.5f,h*.5f,ink);
                                } else {
                                    ink.setTextSize(w*.022f);
                                    ink.setColor(0xff172339);
                                    canvas.drawText((i+1)+" / "+renderer.getPageCount(),w*.5f,h-w*.016f,ink);
                                }
                            }
                            append(output,bitmap,page.getWidth(),page.getHeight(),QUALITY[quality]);
                        } finally {bitmap.recycle();}
                    }
                }
                total=output.getNumberOfPages();
                if(total<1) throw new IOException("All pages appear blank. Copy cancelled.");
                output.save(temp);
            }
            verify(temp,memory,total,"",false);
            PdfMerge.publish(c,temp,dest);
            return total;
        } finally { temp.delete(); }
    }

    static void images(Context app,List<Uri> sources,Uri dest) throws IOException {
        if(sources==null || sources.isEmpty() || sources.size()>100 || dest==null)
            throw new IOException("Choose 1 to 100 images and a destination");
        for(Uri uri:sources) {
            if(uri==null) throw new IOException("Choose valid image files");
            checkDestination(uri.toString(),dest);
        }
        PdfMerge.checkSpace(app,0);
        PDFBoxResourceLoader.init(app);
        MemoryUsageSetting memory=MemoryUsageSetting.setupTempFileOnly().setTempDir(app.getCacheDir());
        File temp=File.createTempFile("photos-",".pdf",app.getCacheDir());
        try {
            try(PDDocument output=new PDDocument(memory)) {
                for(Uri uri:sources) {
                    if(Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                    BitmapFactory.Options options=new BitmapFactory.Options();
                    options.inJustDecodeBounds=true;
                    try(InputStream in=app.getContentResolver().openInputStream(uri)) {
                        BitmapFactory.decodeStream(in,null,options);
                    }
                    if(options.outWidth<1 || options.outHeight<1) throw new IOException("Unreadable image");
                    options.inJustDecodeBounds=false;
                    options.inSampleSize=1;
                    while(Math.max(options.outWidth,options.outHeight)/options.inSampleSize>2400) options.inSampleSize*=2;
                    Bitmap bitmap;
                    try(InputStream in=app.getContentResolver().openInputStream(uri)) {
                        bitmap=BitmapFactory.decodeStream(in,null,options);
                    }
                    if(bitmap==null) throw new IOException("Image unavailable");
                    try {
                        float fit=842f/Math.max(bitmap.getWidth(),bitmap.getHeight());
                        append(output,bitmap,bitmap.getWidth()*fit,bitmap.getHeight()*fit,92);
                    } finally { bitmap.recycle(); }
                }
                output.save(temp);
            }
            verify(temp,memory,sources.size(),"",false);
            PdfMerge.publish(app,temp,dest);
        } finally {temp.delete();}
    }
}
