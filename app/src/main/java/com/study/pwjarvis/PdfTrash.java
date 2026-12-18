package com.study.pwjarvis;

import android.content.Context;
import android.net.Uri;
import com.study.pwjarvis.PdfIndex.Item;
import java.io.*;
import java.security.MessageDigest;
import java.util.*;

/** Private recovery copies. Never schedule deletion of any path supplied by a document provider. */
final class PdfTrash {
    private static final long TTL=30L*24*60*60*1000;
    private static File directory(Context context) { return new File(context.getNoBackupFilesDir(),"pdf-trash"); }
    static final class Record {
        final String key,name,source;
        final long time;
        final File file;
        Record(Context app,String key) throws Exception {
            if(!UUID.fromString(key).toString().equals(key)) throw new IOException("Bad recovery ID");
            this.key=key;
            File dir=directory(app);
            file=new File(dir,key+".pdf");
            try(DataInputStream info=new DataInputStream(new FileInputStream(new File(dir,key+".meta")))) {
                name=info.readUTF();
                source=info.readUTF();
                time=info.readLong();
                if(info.readLong()!=file.length() || file.length()==0) throw new IOException("Invalid backup");
            }
        }
        @Override public String toString() {
            return name+"\n"+android.text.format.DateFormat.format("dd MMM yyyy · HH:mm",time);
        }
    }

    static synchronized List<Record> list(Context app) {
        List<Record> records=new ArrayList<>();
        File dir=directory(app);
        String[] files=dir.list((d,s)->s.endsWith(".meta"));
        if(files!=null) for(String name:files) {
            try {
                Record record=new Record(app,name.substring(0,name.length()-5));
                if(record.time>0 && System.currentTimeMillis()-record.time>=TTL) {
                    if(record.file.delete()) new File(dir,name).delete();
                    else records.add(record);
                } else records.add(record);
            } catch(Exception bad) { PdfDiagnostics.failure(app,"Read trash index",bad); }
        }
        Collections.sort(records,(a,b)->Long.compare(b.time,a.time));
        return records;
    }

    private static byte[] hash(InputStream in,OutputStream out,long expected) throws Exception {
        if(in==null) throw new IOException("Input missing");
        MessageDigest hash=MessageDigest.getInstance("SHA-256");
        byte[] buffer=new byte[65536];
        long total=0;
        for(int n;(n=in.read(buffer))!=-1;) {
            if(n==0 || Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            total+=n;
            if(expected>=0 && total>expected) throw new IOException("Source grew");
            hash.update(buffer,0,n);
            if(out!=null) out.write(buffer,0,n);
        }
        if(total==0 || expected>=0 && total!=expected) throw new IOException("Incomplete backup");
        return hash.digest();
    }

    static synchronized void trash(Context app,Item item,PdfFileOps ops) throws Exception {
        if(item.directory || !PdfIndex.pdf(item.name)) throw new IOException("Only PDFs can be recovered");
        File dir=directory(app);
        if(!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Cannot create recovery folder");
        if(dir.getUsableSpace()-(8L<<20)<Math.max(0,item.size)) throw new IOException("Insufficient space");
        String key=UUID.randomUUID().toString();
        File backup=new File(dir,key+".pdf"), metadata=new File(dir,key+".meta");
        Uri uri=PdfCovers.uri(item.id);
        boolean ready=false;
        try {
            byte[] original;
            try(InputStream in=app.getContentResolver().openInputStream(uri);
                FileOutputStream out=new FileOutputStream(backup)) {
                original=hash(in,out,item.size);
                out.getFD().sync();
            }
            try(InputStream check=new FileInputStream(backup);
                InputStream latest=app.getContentResolver().openInputStream(uri)) {
                if(!MessageDigest.isEqual(original,hash(check,null,backup.length()))
                    || !MessageDigest.isEqual(original,hash(latest,null,backup.length())))
                    throw new IOException("The PDF changed");
            }
            try(FileOutputStream raw=new FileOutputStream(metadata);DataOutputStream info=new DataOutputStream(raw)) {
                info.writeUTF(item.name);
                info.writeUTF(item.id);
                info.writeLong(System.currentTimeMillis());
                info.writeLong(backup.length());
                info.flush(); raw.getFD().sync();
            }
            new Record(app,key);
            // From here even a provider failure after deleting its file must retain the backup.
            ready=true;
            ops.delete(item);
        } finally {
            if(!ready) { backup.delete(); metadata.delete(); }
        }
    }

    static synchronized Record restore(Context app,String key,Uri dest) throws Exception {
        Record record=new Record(app,key);
        PdfMerge.publish(app,record.file,dest);
        if(record.file.delete()) new File(directory(app),key+".meta").delete();
        return record;
    }
}
