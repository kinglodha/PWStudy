package com.study.pwjarvis;

import android.app.*;
import android.content.Intent;
import android.graphics.*;
import android.os.Bundle;
import android.text.InputFilter;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import static com.study.pwjarvis.PdfInk.*;

public final class PdfMarkupActivity extends Activity {
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final ArrayDeque<List<Mark>> undo=new ArrayDeque<>(),redo=new ArrayDeque<>();
    private final int[] palette={0xffffdf28,0xff47da86,0xffff6c9c,0xff468cf8,0xffec3838,0xff171f2d};
    private int tool=PEN, color=3, opacity=42, width=4, page;
    private boolean stylus, dirty, saving;
    private String id;
    private List<Mark> marks;
    private Paper paper;
    private TextView title;
    private PdfRenderSession renderer;
    private Bitmap original;
    private int dp(int n) { return Math.round(n*getResources().getDisplayMetrics().density); }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        id=getIntent().getStringExtra("document_id");
        page=getIntent().getIntExtra("page",-1);
        if(id==null || page<0) { finish(); return; }
        FrameLayout root=new FrameLayout(this);
        root.setBackgroundColor(0xff080e17);
        root.setFitsSystemWindows(true);
        paper=new Paper();
        root.addView(paper,-1,-1);
        HorizontalScrollView scroll=new HorizontalScrollView(this);
        scroll.setBackground(TweakControls.surface(this,0xf61d304a,0xff456380,20));
        LinearLayout bar=new LinearLayout(this);
        scroll.addView(bar);
        FrameLayout.LayoutParams params=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.START);
        params.setMargins(dp(6),dp(6),dp(6),dp(6));
        root.addView(scroll,params);
        TextView move=button(bar,"✥",()->{});
        move.setContentDescription("Drag toolbar to an edge");
        move.setOnTouchListener(new View.OnTouchListener(){
            float x,y;
            public boolean onTouch(View v,MotionEvent e) {
                if(e.getActionMasked()==MotionEvent.ACTION_DOWN) {
                    v.getParent().requestDisallowInterceptTouchEvent(true);
                    x=e.getRawX()-scroll.getX(); y=e.getRawY()-scroll.getY();
                } else if(e.getActionMasked()==MotionEvent.ACTION_MOVE) {
                    float maxX=root.getWidth()-scroll.getWidth()-root.getPaddingRight();
                    float maxY=root.getHeight()-scroll.getHeight()-root.getPaddingBottom();
                    scroll.setX(Math.max(root.getPaddingLeft(),Math.min(maxX,e.getRawX()-x)));
                    scroll.setY(Math.max(root.getPaddingTop(),Math.min(maxY,e.getRawY()-y)));
                }
                return true;
            }
        });
        title=button(bar,"Pen ▾",this::chooseTool);
        button(bar,"Style",this::style);
        button(bar,"Undo",()->history(undo,redo));
        button(bar,"Redo",()->history(redo,undo));
        button(bar,"Save",this::save);
        button(bar,"Close",this::onBackPressed);
        root.addOnLayoutChangeListener((view,l,t,r,b,ol,ot,or,ob)->{
            if(r-l!=or-ol || b-t!=ob-ot) { scroll.setTranslationY(0); scroll.setTranslationX(0); }
        });
        setContentView(root);
        PdfSystemBars.apply(getWindow(), false);
        renderer=new PdfRenderSession(this,id,false);
        renderer.open(error->{
            if(error!=null) { fail(); return; }
            renderer.render(page,1800,0,false,false,(bitmap,failure)->{
                if(bitmap==null) { fail(); return; }
                original=bitmap;
                io.execute(()->{
                    try {
                        List<Mark> saved=PdfInk.read(getApplicationContext(),id,page);
                        runOnUiThread(()->{ marks=saved; paper.invalidate(); });
                    } catch(Exception | OutOfMemoryError e) { runOnUiThread(this::fail); }
                });
            });
        });
    }
    private TextView button(LinearLayout bar,String label,Runnable action) {
        TextView item=new TextView(this);
        item.setText(label); item.setTextSize(15); item.setTextColor(Color.WHITE);
        item.setGravity(Gravity.CENTER); item.setMinWidth(dp(48)); item.setMinHeight(dp(48));
        item.setPadding(dp(10),0,dp(10),0);
        item.setOnClickListener(v->{ if(!saving && marks!=null) action.run(); });
        bar.addView(item);
        return item;
    }
    private void chooseTool() {
        new AlertDialog.Builder(this).setTitle("Markup tool").setSingleChoiceItems(TOOLS,tool,(d,n)->{
            tool=n; title.setText(TOOLS[n]+" ▾"); d.dismiss();
        }).show();
    }
    private SeekBar slider(LinearLayout box,String name,int value,int max) {
        TextView text=new TextView(this); text.setText(name); box.addView(text);
        SeekBar seek=new SeekBar(this);
        seek.setContentDescription(name); seek.setMax(max); seek.setProgress(value);
        box.addView(seek,-1,dp(48));
        return seek;
    }
    private void style() {
        LinearLayout box=new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18),dp(12),dp(18),dp(12));
        LinearLayout colors=new LinearLayout(this);
        HorizontalScrollView row=new HorizontalScrollView(this);
        row.addView(colors); box.addView(row);
        String[] names={"Yellow","Green","Pink","Blue","Red","Ink"};
        for(int i=0;i<palette.length;i++) {
            final int n=i;
            TextView swatch=button(colors,i==color?"✓":"●",()->{
                color=n;
                for(int k=0;k<colors.getChildCount();k++) ((TextView)colors.getChildAt(k)).setText(k==n?"✓":"●");
            });
            swatch.setContentDescription(names[n]); swatch.setTextColor(palette[i]); swatch.setTextSize(24);
            if(i==5) swatch.setBackgroundColor(0xffcad6e6);
        }
        SeekBar thick=slider(box,"Stroke width",width-1,15);
        SeekBar alpha=slider(box,"Highlight opacity",opacity-5,95);
        CheckBox palm=new CheckBox(this); palm.setText("Stylus only · ignore palms and fingers"); palm.setChecked(stylus);
        box.addView(palm);
        new AlertDialog.Builder(this).setTitle("Ink style").setView(box).setPositiveButton("Done",(d,n)->{
            width=thick.getProgress()+1; opacity=alpha.getProgress()+5; stylus=palm.isChecked();
        }).show();
    }
    private void fail() {
        Toast.makeText(this,"Could not open the page or its annotations",Toast.LENGTH_LONG).show();
        finish();
    }
    private void change() {
        if(undo.size()>=100) undo.removeFirst();
        undo.addLast(new ArrayList<>(marks));
        redo.clear(); dirty=true;
    }
    private void history(ArrayDeque<List<Mark>> src,ArrayDeque<List<Mark>> dest) {
        if(src.isEmpty()) return;
        dest.addLast(marks); marks=src.removeLast(); dirty=true; paper.invalidate();
    }
    private void save() {
        if(saving || marks==null) return;
        saving=true;
        List<Mark> snapshot=new ArrayList<>(marks);
        io.execute(()->{
            try {
                PdfInk.save(getApplicationContext(),id,page,snapshot);
                runOnUiThread(()->{ setResult(RESULT_OK); finish(); });
            } catch(Exception | OutOfMemoryError e) {
                runOnUiThread(()->{
                    saving=false;
                    Toast.makeText(this,"Annotations were not saved. Check storage.",Toast.LENGTH_LONG).show();
                });
            }
        });
    }
    @Override public void onBackPressed() {
        if(saving) return;
        if(!dirty) { finish(); return; }
        new AlertDialog.Builder(this).setTitle("Save page annotations?")
            .setPositiveButton("Save",(d,n)->save()).setNeutralButton("Discard",(d,n)->finish())
            .setNegativeButton("Continue editing",null).show();
    }
    @Override protected void onDestroy() {
        if(renderer!=null) renderer.close();
        io.shutdown();
        super.onDestroy();
    }

    private final class Paper extends View {
        private final RectF box=new RectF();
        private final Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);
        private Mark current;
        private int pointer=-1;
        Paper() { super(PdfMarkupActivity.this); }
        @Override protected void onDraw(Canvas canvas) {
            if(original==null || marks==null) return;
            float factor=Math.min(getWidth()/(float)original.getWidth(),getHeight()/(float)original.getHeight());
            float w=factor*original.getWidth(),h=factor*original.getHeight();
            float x=(getWidth()-w)/2,y=(getHeight()-h)/2;
            box.set(x,y,x+w,y+h);
            canvas.drawBitmap(original,null,box,paint);
            int save=canvas.save();
            canvas.translate(x,y);
            canvas.clipRect(0,0,w,h);
            int layer=canvas.saveLayer(0,0,w,h,null);
            for(Mark mark:marks) mark.draw(canvas,w,h);
            if(current!=null) current.draw(canvas,w,h);
            canvas.restoreToCount(layer);
            canvas.restoreToCount(save);
        }
        private void note(Mark mark) {
            EditText text=new EditText(getContext());
            text.setFilters(new InputFilter[]{new InputFilter.LengthFilter(500)});
            text.setHint("Write a study note");
            new AlertDialog.Builder(getContext()).setTitle("Sticky note").setView(text)
                .setPositiveButton("Add",(d,n)->{
                    mark.text=text.getText().toString().trim();
                    if(!mark.text.isEmpty()) { change(); marks.add(mark); invalidate(); }
                }).setNegativeButton("Cancel",null).show();
        }
        @Override public boolean onTouchEvent(MotionEvent e) {
            if(saving || marks==null || box.isEmpty()) return false;
            int event=e.getActionMasked();
            if(event==MotionEvent.ACTION_CANCEL || (event==MotionEvent.ACTION_POINTER_DOWN && !stylus)) {
                pointer=-1; current=null; invalidate(); return true;
            }
            if(event==MotionEvent.ACTION_DOWN || event==MotionEvent.ACTION_POINTER_DOWN) {
                int i=e.getActionIndex();
                int device=e.getToolType(i);
                if(stylus && device!=MotionEvent.TOOL_TYPE_STYLUS && device!=MotionEvent.TOOL_TYPE_ERASER) return true;
                if(!box.contains(e.getX(i),e.getY(i))) return true;
                pointer=e.getPointerId(i);
                int kind=device==MotionEvent.TOOL_TYPE_ERASER ? PIXEL : tool;
                if(marks.size()>=MAX_MARKS && kind!=STROKE) {
                    Toast.makeText(getContext(),"Page markup limit reached",Toast.LENGTH_SHORT).show();
                    pointer=-1; return true;
                }
                int c=kind==HIGHLIGHT?(palette[color]&0xffffff)|(opacity*255/100<<24):palette[color];
                current=new Mark(kind,c,width*.001f*(kind==HIGHLIGHT?5:kind==PIXEL?7:1));
            }
            int i=e.findPointerIndex(pointer);
            if(i<0 || current==null) return true;
            float x=Math.max(0,Math.min(box.width(),e.getX(i)-box.left));
            float y=Math.max(0,Math.min(box.height(),e.getY(i)-box.top));
            if(current.tool==STROKE || current.tool==NOTE) {
                for(int k=marks.size()-1;k>=0;k--) {
                    Mark hit=marks.get(k);
                    if(current.tool==NOTE && hit.tool!=NOTE) continue;
                    if(hit.hit(x,y,box.width(),box.height())) {
                        if(current.tool==STROKE) { change(); marks.remove(k); invalidate(); }
                        else new AlertDialog.Builder(getContext()).setTitle("Note").setMessage(hit.text)
                                .setPositiveButton("Close",null).show();
                        current=null; pointer=-1; return true;
                    }
                }
                if(current.tool==STROKE) return true;
            }
            if(current.points.size()<10000) current.points.add(new PointF(x/box.width(),y/box.height()));
            if(current.tool==NOTE) {
                note(current); current=null; pointer=-1;
            } else if((event==MotionEvent.ACTION_UP || event==MotionEvent.ACTION_POINTER_UP) && e.getActionIndex()==i) {
                change(); marks.add(current); current=null; pointer=-1;
            }
            invalidate(); return true;
        }
    }
}
