package com.study.pwjarvis;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.RectF;
import android.net.Uri;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.Toast;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.io.MemoryUsageSetting;
import com.tom_roush.pdfbox.pdmodel.*;
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.*;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.URI;
import java.util.*;

/** Only local page destinations and explicitly confirmed web URLs are actionable. */
public final class PdfContents {
    interface Jump { void page(int number); }
    public static final class Link {
        final RectF area;
        final int page;
        final String web;
        Link(RectF points,int w,int h,int page,String web) {
            area=new RectF(points.left/w,points.top/h,points.right/w,points.bottom/h);
            this.page=page;
            this.web=web;
        }
        void follow(Activity host,Jump jump) {
            if(page>=0) { jump.page(page);return; }
            String url=safeUrl(web);
            if(url==null) { Toast.makeText(host,"Unsupported link",Toast.LENGTH_SHORT).show();return; }
            new AlertDialog.Builder(host).setTitle("Open external link?").setMessage(url)
                    .setNegativeButton("Cancel",null).setPositiveButton("Open",(dialog,i)->{
                        try {
                            host.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE));
                        } catch(RuntimeException unavailable) { Toast.makeText(host,"No browser available",Toast.LENGTH_SHORT).show(); }
                    }).show();
        }
    }
    static String safeUrl(String raw) {
        if(raw==null || raw.length()>4096) return null;
        try {
            URI checked=new URI(raw).parseServerAuthority();
            String scheme=checked.getScheme();
            if(!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme)) return null;
            if(checked.getRawUserInfo()!=null || checked.getHost()==null || checked.getPort()>65535) return null;
            return checked.toASCIIString();
        } catch(Exception invalid) {return null;}
    }
    @android.annotation.TargetApi(35)
    static List<Link> links(android.graphics.pdf.PdfRenderer.Page page,int count) {
        List<Link> links=new ArrayList<>();
        for(android.graphics.pdf.content.PdfPageGotoLinkContent link:page.getGotoLinks()) {
            int dest=link.getDestination().getPageNumber();
            if(dest>=0 && dest<count) for(RectF region:link.getBounds()) {
                links.add(new Link(region,page.getWidth(),page.getHeight(),dest,null));
                if(links.size()>=512) return links;
            }
        }
        for(android.graphics.pdf.content.PdfPageLinkContent link:page.getLinkContents()) {
            String safe=safeUrl(link.getUri().toString());
            if(safe==null) continue;
            for(RectF region:link.getBounds()) {
                links.add(new Link(region,page.getWidth(),page.getHeight(),-1,safe));
                if(links.size()>=512) return links;
            }
        }
        return links;
    }

    public static final class Entry {
        final String title;
        final int index;
        final List<Entry> children=new ArrayList<>();
        Entry(String title,int index) {this.title=title;this.index=index;}
    }
    static List<Entry> read(Context app,String id) throws Exception {
        PDFBoxResourceLoader.init(app);
        MemoryUsageSetting memory=MemoryUsageSetting.setupTempFileOnly().setTempDir(app.getCacheDir());
        List<Entry> entries=new ArrayList<>();
        try(InputStream input=app.getContentResolver().openInputStream(PdfCovers.uri(id));
            PDDocument doc=PDDocument.load(input,memory)) {
            PDDocumentOutline outline=doc.getDocumentCatalog().getDocumentOutline();
            if(outline!=null) children(doc,outline,entries,new HashSet<>(),0);
        }
        return entries;
    }

    private static void children(PDDocument doc,PDOutlineNode parent,List<Entry> out,Set<Object> seen,int depth) throws Exception {
        if(depth>=16) return;
        for(PDOutlineItem item=parent.getFirstChild();item!=null;item=item.getNextSibling()) {
            if(Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            if(seen.size()>=2000 || !seen.add(item.getCOSObject())) return;
            int target=-1;
            try {
                PDPage page=item.findDestinationPage(doc);
                if(page!=null) target=doc.getPages().indexOf(page);
            } catch(java.io.IOException | RuntimeException invalid) { /* Still include valid descendants. */ }
            String name=item.getTitle();
            if(name==null || name.trim().isEmpty()) name="Untitled";
            Entry row=new Entry(name.substring(0,Math.min(256,name.length())),target);
            children(doc,item,row.children,seen,depth+1);
            if(row.index>=0 || !row.children.isEmpty()) out.add(row);
        }
    }

    static void show(Activity host,List<Entry> entries,Jump jump) {
        if(entries==null || entries.isEmpty()) {
            Toast.makeText(host,entries==null?"Could not read outline":"No embedded outline. Use Chapter tabs.",Toast.LENGTH_LONG).show();
            return;
        }
        ListView list=new ListView(host);
        ArrayAdapter<String> labels=new ArrayAdapter<>(host,android.R.layout.simple_list_item_1);
        list.setAdapter(labels);
        AlertDialog dialog=new AlertDialog.Builder(host).setTitle("Table of contents")
                .setView(list).setNegativeButton("Close",null).create();
        Set<Entry> expanded=new HashSet<>();
        List<Entry> visible=new ArrayList<>();
        Runnable refresh=()->{
            visible.clear();
            List<String> names=new ArrayList<>();
            rows(entries,expanded,visible,names,"");
            labels.setNotifyOnChange(false);
            labels.clear();labels.addAll(names);labels.notifyDataSetChanged();
        };
        list.setOnItemClickListener((parent,row,n,key)->{
            Entry item=visible.get(n);
            if(item.children.isEmpty()) {
                dialog.dismiss();jump.page(item.index);
            } else {
                if(!expanded.add(item)) expanded.remove(item);
                refresh.run();
            }
        });
        refresh.run();
        dialog.show();
    }
    private static void rows(List<Entry> group,Set<Entry> open,List<Entry> visible,List<String> labels,String inset) {
        for(Entry item:group) {
            boolean expanded=open.contains(item);
            boolean leaf=item.children.isEmpty();
            visible.add(item);
            labels.add(inset+(leaf?"":expanded?"▾  ":"▸  ")+item.title+(item.index>=0?"  ·  "+(item.index+1):""));
            if(expanded) {
                if(item.index>=0) {
                    visible.add(new Entry(item.title,item.index));
                    labels.add(inset+"    Open page "+(item.index+1));
                }
                rows(item.children,open,visible,labels,inset.length()<16?inset+"    ":inset);
            }
        }
    }
}
