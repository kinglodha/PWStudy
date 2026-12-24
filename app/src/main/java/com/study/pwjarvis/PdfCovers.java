package com.study.pwjarvis;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.util.LruCache;
import android.widget.ImageView;
import android.view.View;
import java.io.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;

/** Only attached covers request work. Persistent entries require versioned metadata. */
final class PdfCovers {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ThreadPoolExecutor WORKERS = (ThreadPoolExecutor) Executors.newFixedThreadPool(2);
    private static final LruCache<String, Preview> CACHE = new LruCache<String, Preview>((int)Math.max(2L<<20, Math.min(12L<<20, Runtime.getRuntime().maxMemory()/24))) {
        @Override protected int sizeOf(String key, Preview p) { return p.bitmap.getByteCount(); }
    };
    private static final int DISK_LIMIT = 48 * 1024 * 1024;
    private static int writes;
    private static volatile int epoch;
    static final int LOCKED = -2;
    static long diskSize(Context app) {
        File[] files = new File(app.getCacheDir(),"covers-v2").listFiles();
        long bytes = 0;
        if(files!=null) for(File f:files) if(f.getName().endsWith(".cover")) bytes+=f.length();
        return bytes;
    }
    static synchronized long clean(Context app) {
        epoch++;
        clearMemory();
        File[] files=new File(app.getCacheDir(),"covers-v2").listFiles();
        if(files!=null) for(File f:files) if(f.getName().endsWith(".cover")) f.delete();
        return diskSize(app);
    }
    interface Result { void loaded(int pages); }
    private static final class Preview {
        final Bitmap bitmap;
        final int pages;
        Preview(Bitmap bitmap,int pages) { this.bitmap=bitmap; this.pages=pages; }
    }

    static Uri uri(String id) {
        if (id == null || id.isEmpty()) return null;
        return id.startsWith("/") ? Uri.fromFile(new File(id)) : Uri.parse(id);
    }

    static ParcelFileDescriptor open(Context context, String id) throws IOException {
        Uri uri = uri(id);
        if (uri == null) throw new IOException("Document unavailable");
        if ("file".equalsIgnoreCase(uri.getScheme()))
            return ParcelFileDescriptor.open(new File(uri.getPath()), ParcelFileDescriptor.MODE_READ_ONLY);
        if (!"content".equalsIgnoreCase(uri.getScheme())) throw new IOException("Unsupported PDF");
        ParcelFileDescriptor descriptor = context.getContentResolver().openFileDescriptor(uri, "r");
        if (descriptor == null) throw new IOException("Document unavailable");
        return descriptor;
    }

    static void bind(ImageView view, String id, long modified, long bytes) {
        bind(view,id,modified,bytes,pages -> {});
    }

    static void release(ImageView view) {
        if (view.getTag() instanceof Request) {
            Request old = (Request) view.getTag();
            old.cancel();
            view.removeOnAttachStateChangeListener(old);
            view.setTag(null);
        }
    }

    static void bind(ImageView view, String id, long modified, long bytes, Result result) {
        release(view);
        if (id == null) return;
        Request request = new Request(view, id, modified, bytes, result);
        view.setTag(request);
        view.addOnAttachStateChangeListener(request);
        if (view.isAttachedToWindow()) request.onViewAttachedToWindow(view);
    }

    private static final class Request implements View.OnAttachStateChangeListener, Runnable {
        final ImageView view;
        final String id, key;
        final boolean cacheable;
        final Result callback;
        Future<?> task;
        int revision;
        boolean delivered;
        Request(ImageView view, String id, long modified, long bytes, Result callback) {
            this.view=view; this.id=id; this.callback=callback;
            key=modified+":"+bytes+":"+id;
            cacheable=modified>0 && bytes>0;
        }
        @Override public void onViewAttachedToWindow(View v) {
            if (delivered) return;
            Preview hit = cacheable ? CACHE.get(key) : null;
            if (hit!=null) deliver(hit);
            else MAIN.postDelayed(this,45);
        }
        @Override public void onViewDetachedFromWindow(View v) { cancel(); }
        void cancel() {
            MAIN.removeCallbacks(this);
            revision++;
            if (task!=null) {
                task.cancel(true);
                WORKERS.remove((Runnable)task);
                task=null;
            }
        }
        @Override public void run() {
            if (view.getTag()!=this || !view.isAttachedToWindow()) return;
            final int ticket=revision, generation=epoch;
            final int w=Math.max(48,view.getWidth()), h=Math.max(48,view.getHeight());
            Context app=view.getContext().getApplicationContext();
            task=WORKERS.submit(() -> {
                Preview value=null;
                try {
                    File file=cacheable ? diskFile(app,key) : null;
                    if (cacheable) value=CACHE.get(key);
                    if (value==null && file!=null && file.isFile()) {
                        // Check access before displaying a cached page from a revoked grant.
                        try (ParcelFileDescriptor check=open(app,id)) { value=read(file,w,h); }
                    }
                    if (Thread.currentThread().isInterrupted()) return;
                    if (value==null) {
                        value=render(app,id);
                        if (value!=null && value.bitmap!=null && file!=null && !Thread.currentThread().isInterrupted())
                            write(file,value,generation);
                    }
                    if (value!=null && value.bitmap!=null && cacheable && generation==epoch) CACHE.put(key,value);
                } catch (Exception | OutOfMemoryError ignored) { }
                Preview result=value;
                MAIN.post(() -> {
                    if (revision==ticket && view.getTag()==this && view.isAttachedToWindow()) deliver(result);
                });
            });
        }
        void deliver(Preview preview) {
            delivered=true;
            if (preview!=null && preview.bitmap!=null) view.setImageBitmap(preview.bitmap);
            callback.loaded(preview==null ? -1 : preview.pages);
        }
    }

    static void clearMemory() { CACHE.evictAll(); }

    static String digest(String key) {
        try {
            byte[] hash=MessageDigest.getInstance("SHA-256").digest(key.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder out=new StringBuilder(64);
            for(byte b:hash) out.append(Character.forDigit((b&255)>>4,16)).append(Character.forDigit(b&15,16));
            return out.toString();
        } catch (Exception impossible) { throw new IllegalStateException(impossible); }
    }
    private static File diskFile(Context app,String key) {
        File dir=new File(app.getCacheDir(),"covers-v2");
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) return null;
        return new File(dir,digest(key)+".cover");
    }
    private static Preview read(File file,int w,int h) {
        try (DataInputStream input=new DataInputStream(new BufferedInputStream(new FileInputStream(file)))) {
            int pages=input.readInt();
            BitmapFactory.Options options=new BitmapFactory.Options();
            options.inJustDecodeBounds=true;
            input.mark(512*1024);
            BitmapFactory.decodeStream(input,null,options);
            if(options.outWidth<=0 || options.outHeight<=0 || options.outWidth>420 || options.outHeight>520) return null;
            input.reset();
            options.inJustDecodeBounds=false;
            options.inSampleSize=1;
            while(options.outWidth/(options.inSampleSize*2)>=w && options.outHeight/(options.inSampleSize*2)>=h)
                options.inSampleSize*=2;
            Bitmap bitmap=BitmapFactory.decodeStream(input,null,options);
            if (pages<1 || bitmap==null) return null;
            file.setLastModified(System.currentTimeMillis());
            return new Preview(bitmap,pages);
        } catch (IOException e) { return null; }
    }
    private static synchronized void write(File file, Preview value,int generation) {
        if(generation!=epoch) return;
        File temp=new File(file.getPath()+".tmp");
        try {
            try (DataOutputStream out=new DataOutputStream(new BufferedOutputStream(new FileOutputStream(temp)))) {
                out.writeInt(value.pages);
                if (!value.bitmap.compress(Bitmap.CompressFormat.JPEG,91,out)) return;
            }
            if (!temp.renameTo(file) || writes++%16!=0) return;
            File[] files=file.getParentFile().listFiles();
            if (files==null) return;
            long bytes=0;
            for (File child:files) bytes+=child.length();
            if(bytes<=DISK_LIMIT) return;
            Arrays.sort(files,(a,b)->Long.compare(a.lastModified(),b.lastModified()));
            for(File child:files) {
                if(bytes<=DISK_LIMIT) break;
                long size=child.length();
                if(child.delete()) bytes-=size;
            }
        } catch (IOException | SecurityException ignored) { }
        finally { temp.delete(); }
    }

    static int count(Context app, String id) {
        try (ParcelFileDescriptor fd=open(app,id); PdfRenderer renderer=new PdfRenderer(fd)) {
            return renderer.getPageCount();
        } catch (Exception | OutOfMemoryError ignored) { return -1; }
    }

    private static Preview render(Context app, String id) {
        try (ParcelFileDescriptor fd=open(app,id)) {
            PdfRenderer opened;
            try { opened=new PdfRenderer(fd); }
            catch(SecurityException restricted) { return new Preview(null,LOCKED); }
            try(PdfRenderer renderer=opened) {
            if (renderer.getPageCount()==0) return null;
            try (PdfRenderer.Page page=renderer.openPage(0)) {
                int w=page.getWidth(), h=page.getHeight();
                if (w<=0 || h<=0) return null;
                float scale=Math.min(420f/w,520f/h);
                Bitmap cover=Bitmap.createBitmap(Math.max(1, Math.round(w*scale)),
                        Math.max(1, Math.round(h*scale)), Bitmap.Config.ARGB_8888);
                cover.eraseColor(Color.WHITE);
                page.render(cover,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                return new Preview(cover,renderer.getPageCount());
            }
            }
        } catch (Exception | OutOfMemoryError unavailable) { return null; }
    }
}
