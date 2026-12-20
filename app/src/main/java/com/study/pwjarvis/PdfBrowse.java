package com.study.pwjarvis;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.view.*;
import android.widget.*;
import androidx.recyclerview.widget.*;
import kotlinx.coroutines.Job;

/** Virtualized page browser. Tapping a page returns to its full zoom and study controls. */
final class PdfBrowse extends RecyclerView.Adapter<PdfBrowse.Cell> {
    interface Jump { void page(int index); }
    static final int VERTICAL=0, HORIZONTAL=1, GRID=2;
    private final Activity host;
    private final PdfRenderSession session;
    private final int mode, rotation;
    private final boolean crop;
    private final ColorFilter colors;
    private final Jump jump;
    private final Dialog dialog;
    private final RecyclerView list;
    private final int columns;
    private int active;
    private final TextView position;

    PdfBrowse(Activity host, PdfRenderSession session, int start, int mode, int rotation,
              boolean crop, ColorFilter colors, boolean fullscreen, Jump jump) {
        this.host=host;
        this.session=session;
        this.mode=mode;
        this.rotation=rotation;
        this.crop=crop;
        this.colors=colors;
        this.jump=jump;
        active=start;
        dialog=new Dialog(host,android.R.style.Theme_Material_NoActionBar);
        LinearLayout root=new LinearLayout(host);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);
        root.setBackgroundColor(Color.BLACK);
        position=new TextView(host);
        position.setGravity(Gravity.CENTER);
        position.setTextColor(Color.WHITE);
        position.setTextSize(15);
        position.setMinimumHeight(dp(48));
        position.setOnClickListener(v->dialog.dismiss());
        root.addView(position,-1,-2);
        list=new RecyclerView(host);
        list.setItemAnimator(null);
        list.setItemViewCacheSize(1);
        list.getRecycledViewPool().setMaxRecycledViews(0,4);
        columns=mode==GRID ? Math.max(2,Math.min(6,host.getResources().getConfiguration().screenWidthDp/114)) : 1;
        LinearLayoutManager layout=mode==GRID ? new GridLayoutManager(host,columns) :
                new LinearLayoutManager(host,mode==HORIZONTAL?RecyclerView.HORIZONTAL:RecyclerView.VERTICAL,false);
        list.setLayoutManager(layout);
        if(mode==HORIZONTAL) new PagerSnapHelper().attachToRecyclerView(list);
        list.setAdapter(this);
        root.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        dialog.setContentView(root);
        dialog.setOnDismissListener(d->{
            list.setAdapter(null);
            if(mode!=GRID && !host.isFinishing() && !host.isDestroyed() && active!=start) jump.page(active);
        });
        updatePosition();
        list.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrolled(RecyclerView v,int dx,int dy) {
                View view=v.findChildViewUnder(v.getWidth()/2f,v.getHeight()/2f);
                int index=view==null ? layout.findFirstVisibleItemPosition() : v.getChildAdapterPosition(view);
                if(index>=0) { active=index; updatePosition(); }
            }
        });
        layout.scrollToPositionWithOffset(start,0);
        dialog.show();
        PdfSystemBars.apply(dialog.getWindow(), fullscreen);
    }

    private void updatePosition() {
        position.setText("‹  "+(mode==GRID?"All pages":mode==VERTICAL?"Continuous":"Swipe")
                +"    ·    "+(active+1)+" / "+getItemCount()+"    ·    Tap page to zoom");
    }
    private int dp(int value) { return Math.round(value*host.getResources().getDisplayMetrics().density); }
    @Override public int getItemCount() { return session.getPageCount(); }

    static final class Cell extends RecyclerView.ViewHolder {
        final ImageView image;
        final TextView number;
        Job job;
        Cell(FrameLayout box,ImageView image,TextView number) {
            super(box);
            this.image=image;
            this.number=number;
        }
        void release() {
            if(job!=null) job.cancel(null);
            job=null;
            image.setImageDrawable(null);
        }
    }

    @Override public Cell onCreateViewHolder(ViewGroup parent,int type) {
        FrameLayout box=new FrameLayout(host);
        box.setPadding(dp(3),dp(3),dp(3),dp(3));
        box.setLayoutParams(new RecyclerView.LayoutParams(-1,mode==HORIZONTAL?-1:dp(200)));
        ImageView image=new ImageView(host);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setColorFilter(colors);
        box.addView(image,new FrameLayout.LayoutParams(-1,-1));
        TextView label=new TextView(host);
        label.setPadding(dp(6),dp(3),dp(6),dp(3));
        label.setTextColor(Color.WHITE);
        label.setBackgroundColor(0xcc162338);
        box.addView(label,new FrameLayout.LayoutParams(-2,-2,Gravity.END|Gravity.BOTTOM));
        return new Cell(box,image,label);
    }

    @Override public void onBindViewHolder(Cell cell,int index) {
        cell.release();
        final int width=Math.max(dp(70),list.getWidth()/columns-dp(6));
        if(mode!=HORIZONTAL) cell.itemView.getLayoutParams().height=width*7/5+dp(6);
        cell.number.setText(String.valueOf(index+1));
        cell.itemView.setContentDescription("Open page "+(index+1));
        cell.itemView.setOnClickListener(v->{
            active=index;
            dialog.dismiss();
            if(mode==GRID) jump.page(index);
        });
        cell.job=session.render(index,Math.min(mode==GRID?480:1600,width),rotation,crop,false,(bitmap,error)->{
            if(cell.getBindingAdapterPosition()!=index || !dialog.isShowing()) return;
            if(bitmap==null) { cell.number.setText("Page "+(index+1)+" unavailable"); return; }
            if(mode==VERTICAL) {
                cell.itemView.getLayoutParams().height=Math.min(width*6,
                        Math.max(dp(48),Math.round(width*(bitmap.getHeight()/(float)bitmap.getWidth()))))+dp(6);
                cell.itemView.requestLayout();
            }
            cell.image.setImageBitmap(bitmap);
        });
    }
    @Override public void onViewRecycled(Cell cell) { cell.release(); }
}
