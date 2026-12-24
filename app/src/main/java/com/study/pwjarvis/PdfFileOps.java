package com.study.pwjarvis;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import androidx.documentfile.provider.DocumentFile;
import com.study.pwjarvis.PdfIndex.Item;
import java.io.*;
import java.util.*;
import java.security.MessageDigest;

/** Disk operations only on the worker. Never replace a name, and verify copies before a move. */
final class PdfFileOps {
    final Context app;
    PdfFileOps(Context c) { app=c.getApplicationContext(); }

    private File local(Uri uri) throws Exception {
        File file=new File(uri.getPath());
        String base=Environment.getExternalStorageDirectory().getCanonicalPath()+File.separator;
        String path=file.getCanonicalPath();
        if(!file.isFile() || !file.getAbsolutePath().equals(path) || !path.startsWith(base)
                || path.startsWith(base+"Android/data/") || path.startsWith(base+"Android/obb/"))
            throw new IOException("Invalid path");
        return file;
    }
    private void validate(Item item) throws Exception {
        if(item==null || item.name==null || item.name.length()<4 || item.directory
                || !PdfIndex.pdf(item.name) || item.name.indexOf('/')>=0 || item.name.indexOf('\\')>=0)
            throw new IOException("Expected one PDF");
        Uri uri=PdfCovers.uri(item.id);
        if(uri==null) throw new IOException("Invalid PDF identifier");
        String name;
        long size,modified;
        if("file".equals(uri.getScheme())) {
            File file=local(uri);
            name=file.getName(); size=file.length(); modified=file.lastModified();
        } else {
            if(!"content".equals(uri.getScheme()) || !DocumentsContract.isDocumentUri(app,uri))
                throw new IOException("Pick a local document");
            String[] fields={Document.COLUMN_DISPLAY_NAME,Document.COLUMN_MIME_TYPE,
                    Document.COLUMN_SIZE,Document.COLUMN_LAST_MODIFIED};
            try(Cursor c=app.getContentResolver().query(uri,fields,null,null,null)) {
                if(c==null || c.getCount()!=1 || !c.moveToFirst() || Document.MIME_TYPE_DIR.equals(c.getString(1)))
                    throw new IOException("Not a file");
                name=c.getString(0); size=c.isNull(2)?-1:c.getLong(2); modified=c.getLong(3);
            }
        }
        if(!item.name.equals(name) || (item.size>=0 && item.size!=size)
                || (item.modified>0 && item.modified!=modified)) throw new IOException("Source changed");
    }
    private byte[] stream(Uri uri,long expected,OutputStream output) throws Exception {
        if(uri==null) throw new IOException("Invalid PDF URI");
        MessageDigest digest=MessageDigest.getInstance("SHA-256");
        byte[] buffer=new byte[65536];
        long total=0;
        try(InputStream in=app.getContentResolver().openInputStream(uri)) {
            if(in==null) throw new IOException("Cannot read");
            int n;
            while((n=in.read(buffer))!=-1) {
                if(n==0 || Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                total+=n;
                if(expected>=0 && total>expected) throw new IOException("File grew");
                digest.update(buffer,0,n);
                if(output!=null) output.write(buffer,0,n);
            }
        }
        if(total==0 || expected>=0 && total!=expected) throw new IOException("Incomplete copy");
        return digest.digest();
    }
    void delete(Item file) throws Exception {
        validate(file);
        Uri uri=PdfCovers.uri(file.id);
        if("file".equals(uri.getScheme())) {
            if(!local(uri).delete()) throw new IOException("Access denied");
        } else if(!DocumentsContract.deleteDocument(app.getContentResolver(),uri)) throw new IOException("Access denied");
    }
    String transfer(Item file,DocumentFile folder,boolean move) throws Exception {
        validate(file);
        Uri source=PdfCovers.uri(file.id);
        if(folder==null || !folder.isDirectory() || folder.findFile(file.name)!=null)
            throw new IOException("Name already used or inaccessible folder");
        if (file.size > 0 && "file".equals(folder.getUri().getScheme())
                && new File(folder.getUri().getPath()).getUsableSpace() < file.size)
            throw new IOException("Free more storage in the destination folder");
        // Snapshot child identities before creation. Do not use DocumentFile.listFiles()
        // here: its SAF implementation can turn a failed provider query into an empty array.
        Set<String> existingChildren=new HashSet<>();
        Uri folderUri=folder.getUri();
        if("file".equals(folderUri.getScheme())) {
            File[] children=new File(folderUri.getPath()).listFiles();
            if(children==null) throw new IOException("Cannot inspect destination folder");
            for(File child:children) existingChildren.add(child.getCanonicalPath());
        } else if("content".equals(folderUri.getScheme())) {
            String parentId=DocumentsContract.getDocumentId(folderUri);
            Uri childrenUri=DocumentsContract.buildChildDocumentsUriUsingTree(folderUri,parentId);
            try(Cursor children=app.getContentResolver().query(childrenUri,
                    new String[]{Document.COLUMN_DOCUMENT_ID},null,null,null)) {
                if(children==null) throw new IOException("Cannot inspect destination folder");
                while(children.moveToNext()) {
                    String childId=children.getString(0);
                    if(childId==null) throw new IOException("Cannot verify existing destination identities");
                    Uri childUri=DocumentsContract.buildDocumentUriUsingTree(folderUri,childId);
                    String childKey=PdfMerge.identity(childUri);
                    if(childKey==null) throw new IOException("Cannot verify existing destination identities");
                    existingChildren.add(childKey);
                }
            }
        } else {
            throw new IOException("Unsupported destination folder");
        }
        DocumentFile created=folder.createFile("application/pdf",file.name);
        if(created==null) throw new IOException("Cannot create file");
        Uri out;
        String key;
        byte[] copied;
        // A provider must not be allowed to hand back the source as its
        // "new" destination. Only delete a failed destination after proving
        // that its identity is distinct from the source identity.
        boolean destinationProvenDistinct=false;
        try {
            if(!created.isFile()) throw new IOException("Cannot create file");
            out=created.getUri();
            key=PdfMerge.identity(out);
            String sourceKey=PdfMerge.identity(source);
            if(key==null || sourceKey==null) throw new IOException("Cannot verify destination identity");
            if(key.equals(sourceKey)) throw new IOException("Same file");
            if(existingChildren.contains(key))
                throw new IOException("Provider returned an existing destination");
            destinationProvenDistinct=true;
            try(InputStream check=app.getContentResolver().openInputStream(out)) {
                if(check==null || check.read()!=-1) throw new IOException("Destination already contains data");
            }
            try(OutputStream output=app.getContentResolver().openOutputStream(out,"w")) {
                if(output==null) throw new IOException("Folder is read-only");
                copied=stream(source,file.size,output);
            }
            if(!MessageDigest.isEqual(copied,stream(out,file.size,null)))
                throw new IOException("Readback failed");
        } catch(Exception failure) {
            // Every post-create check belongs to this guard: even an unusable,
            // non-empty, aliased or unreadable destination must not be left behind.
            // The source is never touched by this cleanup path.
            try {
                if(destinationProvenDistinct) {
                    // Re-resolve both identities immediately before deletion. A
                    // provider may change the document behind a returned URI.
                    String cleanupKey=PdfMerge.identity(created.getUri());
                    String cleanupSourceKey=PdfMerge.identity(source);
                    if(cleanupKey!=null && cleanupSourceKey!=null
                            && !cleanupKey.equals(cleanupSourceKey)) {
                        if(created.exists() && !created.delete())
                            failure.addSuppressed(new IOException("Could not remove incomplete destination"));
                    } else {
                        failure.addSuppressed(new IOException(
                                "Destination identity changed or became unknown; cleanup skipped to protect source"));
                    }
                } else {
                    // The provider identity is unknown or aliases the source.
                    // Leave it untouched rather than risk deleting the user's PDF.
                    failure.addSuppressed(new IOException(
                            "Destination identity was not proven distinct; cleanup skipped to protect source"));
                }
            } catch(Exception cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
        // Once a complete, verified copy exists, keep it if source verification
        // or deletion fails. That is safer than risking loss on an ambiguous
        // provider delete result during a move.
        if(move) {
            if(!MessageDigest.isEqual(copied,stream(source,file.size,null))) throw new IOException("File changed");
            delete(file);
        }
        return key.startsWith("/") && file.id.startsWith("/") ? key : out.toString();
    }
    List<List<Item>> duplicates(PdfIndex source) throws Exception {
        Map<Long,List<Item>> sizes=new LinkedHashMap<>();
        for(Item item:source.items.values()) {
            if(item==null || item.directory || item.size<=0 || item.id==null || item.id.isEmpty()
                    || item.name==null || item.name.length()<4 || !PdfIndex.pdf(item.name)) continue;
            if(!sizes.containsKey(item.size)) sizes.put(item.size,new ArrayList<>());
            sizes.get(item.size).add(item);
        }
        List<List<Item>> groups=new ArrayList<>();
        for(List<Item> items:sizes.values()) {
            if(items.size()<2) continue;
            Map<String,List<Item>> matches=new LinkedHashMap<>();
            for(Item item:items) {
                if(Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                try {
                    String hash=android.util.Base64.encodeToString(stream(PdfCovers.uri(item.id),item.size,null),android.util.Base64.NO_WRAP);
                    if(!matches.containsKey(hash)) matches.put(hash,new ArrayList<>());
                    matches.get(hash).add(item);
                } catch(IOException | RuntimeException unavailable) { /* An unreadable or failing provider is never a match. */ }
            }
            for(List<Item> group:matches.values()) if(group.size()>1) groups.add(group);
        }
        return groups;
    }
}
