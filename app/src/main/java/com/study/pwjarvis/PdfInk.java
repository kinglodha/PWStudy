package com.study.pwjarvis;

import android.content.Context;
import android.graphics.*;
import android.util.AtomicFile;
import org.json.JSONArray;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Page coordinates are normalized before any viewer crop, rotation or viewport transform. */
final class PdfInk {
    static final int PEN=0, HIGHLIGHT=1, UNDERLINE=2, STRIKE=3, WAVE=4, LINE=5, ARROW=6,
            BOX=7, CIRCLE=8, NOTE=9, PIXEL=10, STROKE=11;
    static final String[] TOOLS={"Pen","Highlight","Underline","Strikethrough","Squiggly",
            "Line","Arrow","Rectangle","Ellipse","Sticky note","Pixel eraser","Stroke eraser"};
    static final int MAX_MARKS=1500;
    private static final int LIMIT=4*1024*1024;

    static final class Mark {
        final int tool, color;
        final float width;
        final List<PointF> points=new ArrayList<>();
        String text="";
        Mark(int tool,int color,float width) { this.tool=tool; this.color=color; this.width=width; }
        private float x(int i,float w) { return points.get(i).x*w; }
        private float y(int i,float h) { return points.get(i).y*h; }

        Path path(float w,float h) {
            Path p=new Path();
            if(points.isEmpty()) return p;
            int end=points.size()-1;
            float x=x(0,w),y=y(0,h),a=x(end,w),b=y(end,h);
            RectF bounds=new RectF(Math.min(x,a),Math.min(y,b),Math.max(x,a),Math.max(y,b));
            if(tool==BOX) p.addRect(bounds,Path.Direction.CW);
            else if(tool==CIRCLE) p.addOval(bounds,Path.Direction.CW);
            else if(tool==NOTE) p.addRoundRect(new RectF(x-w*.02f,y-w*.02f,x+w*.02f,y+w*.02f),
                    w*.006f,w*.006f,Path.Direction.CW);
            else if(tool==PEN || tool==PIXEL) {
                p.moveTo(x,y);
                for(int n=1;n<end;n++) p.quadTo(x(n,w),y(n,h),
                        (x(n,w)+x(n+1,w))/2,(y(n,h)+y(n+1,h))/2);
                p.lineTo(a+.01f,b);
            } else if(tool==WAVE) {
                p.moveTo(x,y);
                int count=Math.max(1,Math.round(Math.abs(a-x)/Math.max(1,w*.007f)));
                for(int n=1;n<=count;n++) p.lineTo(x+(a-x)*n/count,y+(n%2==0?0:w*.0035f));
            } else {
                if(tool==UNDERLINE || tool==HIGHLIGHT) b=y;
                if(tool==STRIKE) { y=(y+b)/2; b=y; }
                p.moveTo(x,y);
                p.lineTo(a,b);
                if(tool==ARROW) {
                    double angle=Math.atan2(b-y,a-x);
                    for(int sign:new int[]{-1,1}) {
                        double theta=angle+sign*.52;
                        p.moveTo(a,b);
                        p.lineTo(a-(float)Math.cos(theta)*w*.025f,b-(float)Math.sin(theta)*w*.025f);
                    }
                }
            }
            return p;
        }

        void draw(Canvas canvas,float w,float h) {
            Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setStyle(tool==NOTE ? Paint.Style.FILL : Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setColor(color);
            p.setStrokeWidth(Math.max(1,width*w));
            if(tool==PIXEL) p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
            canvas.drawPath(path(w,h),p);
            if(tool==NOTE && !points.isEmpty()) {
                p.setColor(Color.BLACK);
                p.setTextAlign(Paint.Align.CENTER);
                p.setTextSize(w*.027f);
                canvas.drawText("i",x(0,w),y(0,h)+w*.009f,p);
            }
        }
        boolean hit(float x,float y,float w,float h) {
            if(tool==PIXEL) return false;
            Paint p=new Paint();
            p.setStyle(tool==NOTE ? Paint.Style.FILL : Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeWidth(Math.max(w*.026f,width*w));
            Path shape=new Path();
            p.getFillPath(path(w,h),shape);
            Region region=new Region();
            region.setPath(shape,new Region(0,0,(int)w,(int)h));
            return region.contains((int)x,(int)y);
        }
    }

    static void draw(Canvas canvas,List<Mark> marks,float w,float h) {
        if(marks.isEmpty()) return;
        int layer=canvas.saveLayer(0,0,w,h,null);
        for(Mark mark:marks) mark.draw(canvas,w,h);
        canvas.restoreToCount(layer);
    }

    private static File dir(Context app,String id) {
        return new File(new File(app.getFilesDir(),"pdf-marks"),PdfCovers.digest(id));
    }
    static synchronized boolean move(Context app,String from,String to) {
        if(Objects.equals(from,to)) return true;
        File folder=dir(app,from), destination=dir(app,to);
        if(!folder.exists()) return true;
        if(!folder.isDirectory()) {
            PdfDiagnostics.failure(app,"Move annotations",new IOException("Source annotation path is not a directory"));
            return false;
        }
        if(destination.exists()) {
            PdfDiagnostics.failure(app,"Move annotations",new IOException("Destination annotations already exist"));
            return false;
        }
        if(folder.renameTo(destination)) return true;
        PdfDiagnostics.failure(app,"Move annotations",new IOException("Could not move annotation directory"));
        return false;
    }
    static boolean annotated(Context app,String id) {
        File[] pages=dir(app,id).listFiles((folder,name)->name.endsWith(".ink"));
        return pages!=null && pages.length>0;
    }
    static synchronized List<Mark> read(Context app,String id,int page) throws Exception {
        File file=new File(dir(app,id),page+".ink");
        List<Mark> result=new ArrayList<>();
        AtomicFile safe=new AtomicFile(file);
        if(!file.exists() && !new File(file+".bak").exists()) return result;
        if(file.length()>LIMIT) throw new IOException("Markup too large");
        JSONArray array=new JSONArray(new String(safe.readFully(),StandardCharsets.UTF_8));
        if(array.length()>MAX_MARKS) throw new IOException("Markup limit");
        for(int i=0;i<array.length();i++) {
            JSONArray data=array.getJSONArray(i);
            int tool=data.getInt(0);
            if(tool<0 || tool>=STROKE || data.length()<6 || data.length()>20004) throw new IOException();
            Mark mark=new Mark(tool,data.getInt(1),Math.min(.2f,Math.max(.0001f,(float)data.getDouble(2))));
            mark.text=data.getString(3);
            for(int n=4;n<data.length();n+=2) {
                int x=data.getInt(n),y=data.getInt(n+1);
                if(x<0 || x>100000 || y<0 || y>100000) throw new IOException();
                mark.points.add(new PointF(x/100000f,y/100000f));
            }
            result.add(mark);
        }
        return result;
    }
    static synchronized void save(Context app,String id,int page,List<Mark> marks) throws Exception {
        File dir=dir(app,id);
        if(!dir.isDirectory() && !dir.mkdirs()) throw new IOException("No writable storage");
        File file=new File(dir,page+".ink");
        AtomicFile safe=new AtomicFile(file);
        if(marks.isEmpty()) {
            safe.delete();
            if(file.exists()) throw new IOException("Could not clear annotations");
            return;
        }
        JSONArray array=new JSONArray();
        for(Mark m:marks) {
            JSONArray row=new JSONArray().put(m.tool).put(m.color).put(m.width).put(m.text);
            for(PointF p:m.points) row.put(Math.round(p.x*100000)).put(Math.round(p.y*100000));
            array.put(row);
        }
        byte[] bytes=array.toString().getBytes(StandardCharsets.UTF_8);
        if(bytes.length>LIMIT) throw new IOException("Too many marks on this page");
        FileOutputStream out=safe.startWrite();
        try { out.write(bytes); safe.finishWrite(out); }
        catch(IOException ex) { safe.failWrite(out); throw ex; }
    }

    static void overlay(Context app,String id,int page,Bitmap target) {
        try { draw(new Canvas(target),read(app,id,page),target.getWidth(),target.getHeight()); }
        catch(Exception e) { PdfDiagnostics.failure(app,"Read marks",e); }
    }

    static class Entry {
        final int page;
        final String label;
        Entry(int page,String label) { this.page=page; this.label=label; }
        @Override public String toString() { return "Page "+(page+1)+" · "+label; }
    }
    static List<Entry> summary(Context app,String id,int count) throws Exception {
        List<Entry> result=new ArrayList<>();
        File[] files=dir(app,id).listFiles((folder,name)->name.matches("[0-9]+[.]ink"));
        if(files!=null) for(File file:files) {
            int page=Integer.parseInt(file.getName().split("[.]")[0]);
            if(page>=count) continue;
            for(Mark m:read(app,id,page)) if(m.tool!=PIXEL)
                result.add(new Entry(page,m.tool==NOTE?m.text:TOOLS[m.tool]));
        }
        Collections.sort(result,(a,b)->Integer.compare(a.page,b.page));
        return result;
    }
}
