package com.study.pwjarvis;

import android.animation.ValueAnimator;
import android.graphics.*;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import androidx.recyclerview.widget.*;
import com.study.pwjarvis.PdfCatalog.Row;
import com.study.pwjarvis.PdfIndex.Item;
import java.util.*;
import static com.study.pwjarvis.DocumentUi.*;

/** The adapter keeps one immutable content snapshot per result so partial scans can use DiffUtil. */
final class PdfCards extends androidx.recyclerview.widget.ListAdapter<Row, PdfCards.Holder> {
    interface Events {
        void open(Item file);
        void select(Item file);
        void longSelect(Item file);
        void actions(Item file);
        void favorite(Item file);
        void pages(Item file,int count);
        Item cover(Item file);
    }
    private static final DiffUtil.ItemCallback<Row> DIFF = new DiffUtil.ItemCallback<Row>() {
        @Override public boolean areItemsTheSame(Row a,Row b) { return a.file.id.equals(b.file.id); }
        @Override public boolean areContentsTheSame(Row a,Row b) { return a.same(b); }
    };
    private final DocumentUi ui;
    private final Events events;
    private int type;
    PdfCards(DocumentUi ui,Events events) { super(DIFF); this.ui=ui; this.events=events; }
    void configure(String layout,boolean showCovers,boolean folderPreview,boolean selecting,
                   boolean hideRead,int cellWidth) {
        int next=Arrays.asList(PdfCatalog.LAYOUTS).indexOf(layout) | (showCovers?4:0)
                | (folderPreview?8:0) | (selecting?16:0) | (hideRead?32:0)
                | (cellWidth<120?64:0);
        if(next!=type) {
            type=next;
            if (getItemCount()>0) notifyItemRangeChanged(0,getItemCount());
        }
    }
    @Override public int getItemViewType(int pos) { return type; }
    @Override public Holder onCreateViewHolder(ViewGroup parent,int viewType) { return new Holder(ui,viewType); }
    @Override public void onBindViewHolder(Holder holder,int position) { holder.bind(getItem(position),events); }
    @Override public void onViewRecycled(Holder holder) { holder.thumb.clear(); }
    @Override public void onViewDetachedFromWindow(Holder holder) { holder.thumb.stop(); }
    @Override public void onViewAttachedToWindow(Holder holder) { holder.thumb.start(); }

    static final class Thumbnail extends FrameLayout {
        final DocumentUi u;
        final ImageView picture;
        final TextView count;
        final View shimmer;
        boolean pending;
        ValueAnimator animator;
        Thumbnail(DocumentUi u) {
            super(u.host); this.u=u;
            setPadding(u.dp(1),u.dp(1),u.dp(1),u.dp(1));
            setBackground(u.shape(u.raised,9,u.border));
            setClipToOutline(true);
            picture=new ImageView(u.host);
            picture.setBackground(u.shape(u.raised,8,0));
            picture.setClipToOutline(true);
            picture.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            addView(picture,new FrameLayout.LayoutParams(FILL,FILL));
            shimmer=new View(u.host);
            shimmer.setBackground(new android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                    new int[]{0x00ffffff,0x28ffffff,0x00ffffff}));
            addView(shimmer,new FrameLayout.LayoutParams(FILL,FILL));
            count=u.label("",10,Color.WHITE);
            count.setBackground(u.shape(0xdb101926,6,0));
            count.setPadding(u.dp(4),u.dp(2),u.dp(4),u.dp(2));
            FrameLayout.LayoutParams corner=new FrameLayout.LayoutParams(WRAP,WRAP,Gravity.BOTTOM|Gravity.END);
            corner.setMargins(0,0,u.dp(4),u.dp(4));
            addView(count,corner);
        }
        void clear() {
            PdfCovers.release(picture);
            picture.setImageDrawable(null);
            pending=false;
            stop();
        }
        void start() {
            if (!pending || !isAttachedToWindow() || animator!=null) return;
            if(android.os.Build.VERSION.SDK_INT>=26 && !ValueAnimator.areAnimatorsEnabled()) return;
            shimmer.setVisibility(VISIBLE);
            animator=ValueAnimator.ofFloat(-1f,1f);
            animator.setDuration(1150);
            animator.setRepeatCount(ValueAnimator.INFINITE);
            animator.addUpdateListener(a -> shimmer.setTranslationX((float)a.getAnimatedValue()*getWidth()));
            animator.start();
        }
        void stop() {
            if(animator!=null) { animator.cancel(); animator=null; }
            shimmer.setVisibility(GONE);
        }
        @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); start(); }
        @Override protected void onDetachedFromWindow() { stop(); super.onDetachedFromWindow(); }
        void showPages(int pages) {
            count.setVisibility(pages==0?GONE:VISIBLE);
            count.setText(pages==PdfCovers.LOCKED?"🔒":pages<0?"!":pages+"p");
            count.setContentDescription(pages==PdfCovers.LOCKED?"Password required or restricted PDF":pages<0?"Preview unavailable":pages+" pages");
        }
        void bind(Item file,boolean directory,int pages,PdfCovers.Result ready) {
            clear();
            picture.setScaleType(ImageView.ScaleType.CENTER);
            picture.setImageDrawable(u.icon(directory?FOLDER:FILE,u.accent,28));
            showPages(directory?0:pages);
            if(file==null) return;
            pending=true;
            start();
            PdfCovers.bind(picture,file.id,file.modified,file.size,n -> {
                pending=false; stop();
                if(n>0) picture.setScaleType(ImageView.ScaleType.CENTER_CROP);
                if(!directory) {
                    showPages(n);
                    ready.loaded(n);
                }
            });
        }
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final DocumentUi u;
        final LinearLayout card,body,details,actions;
        final boolean list,compact,selecting,narrow,covers,folderPreview,hideRead;
        final Thumbnail thumb;
        final TextView name,meta,tag;
        final ImageView favorite,menu,check;
        final ProgressBar progress;
        String lastId;
        Holder(DocumentUi u,int type) {
            super(u.column());
            this.u=u;
            list=(type&3)<2; compact=(type&3)==1; selecting=(type&16)!=0;
            covers=(type&4)!=0 && !compact; folderPreview=(type&8)!=0;
            hideRead=(type&32)!=0; narrow=(type&64)!=0;
            card=(LinearLayout)itemView;
            RecyclerView.LayoutParams lp=new RecyclerView.LayoutParams(FILL,WRAP);
            lp.setMargins(u.dp(4),u.dp(4),u.dp(4),u.dp(4));
            card.setLayoutParams(lp);
            card.setFocusable(true);
            card.setClipToOutline(true);
            body=list?u.row():u.column();
            int pad=u.dp(list?8:6);
            body.setPadding(pad,pad,list?0:pad,list?pad:0);
            body.setMinimumHeight(u.dp(52));
            card.addView(body);
            thumb=new Thumbnail(u);
            body.addView(thumb,list?u.dp(56):FILL,u.dp(list?74:(type&3)==3?168:116));
            details=u.column();
            details.setPadding(u.dp(list?8:2),u.dp(list?0:8),u.dp(2),0);
            body.addView(details,list?u.flex():new LinearLayout.LayoutParams(FILL,WRAP));
            name=u.label("",compact?14:15,u.text);
            name.setTypeface(MEDIUM);
            name.setMaxLines(2);
            name.setMinLines(list?1:2);
            name.setEllipsize(TextUtils.TruncateAt.END);
            details.addView(name);
            meta=u.label("",12,u.muted);
            meta.setPadding(0,u.dp(4),0,0);
            meta.setMaxLines(2);
            meta.setEllipsize(TextUtils.TruncateAt.END);
            details.addView(meta);
            tag=u.label("",12,u.accent);
            tag.setSingleLine();
            tag.setEllipsize(TextUtils.TruncateAt.END);
            tag.setPadding(0,u.dp(4),0,0);
            details.addView(tag);
            actions=u.row();
            actions.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
            body.addView(actions,list?WRAP:FILL,u.dp(48));
            check=u.iconButton(SELECT,"Select",()->{});
            menu=u.iconButton(MORE,"PDF options",()->{});
            favorite=u.iconButton(HEART,"Favorite",()->{});
            for (ImageView icon:new ImageView[]{check,favorite,menu}) actions.addView(icon,u.dp(48),u.dp(48));
            progress=u.progress(0);
            card.addView(progress,FILL,u.dp(3));
        }
        void bind(Row row, Events events) {
            Item f=row.file;
            card.setBackground(u.touch(row.selected?u.active:u.panel));
            card.setSelected(row.selected);
            card.setOnClickListener(v -> { if(selecting) events.select(f); else events.open(f); });
            card.setOnLongClickListener(v -> { events.longSelect(f); return true; });
            boolean visible=covers && (!f.directory||folderPreview);
            thumb.setVisibility(visible?View.VISIBLE:View.GONE);
            if(visible) thumb.bind(events.cover(f),f.directory,row.pages,n -> {
                events.pages(f,n);
                if(n<0) meta.setText("Preview unavailable · "+size(f));
            }); else thumb.clear();
            name.setText((row.pinned?"↑  ":"") + f.name);
            String state=row.done?"Read":row.progress>0 ? row.progress+"%" : hideRead?"PDF":"● Unread";
            if(f.size==0) state="Empty PDF";
            else if(row.pages<0) state="Check PDF";
            else if(f.size>0 && f.size<128) state="Tiny PDF";
            String date=f.modified<=0?"":android.text.format.DateFormat.format("dd MMM yyyy",f.modified).toString();
            String folder=row.path.substring(row.path.lastIndexOf('/')+1);
            String info=f.directory?"Folder":state+" · "+size(f)
                    +(list && !compact && !date.isEmpty()?" · "+date:"")
                    +(list && !compact && !folder.isEmpty()?" · "+folder:"");
            meta.setText(info);
            meta.setTextColor(!f.directory && (f.size==0 || row.pages<0)?u.amber:u.muted);
            String category=row.tag;
            if(category.isEmpty() && !row.subject.equals("Needs review")) category=row.subject;
            if(row.fresh) category="NEW"+(category.isEmpty()?"":"  ·  "+category);
            if(narrow && row.favorite) category="♥ "+category;
            tag.setText(category);
            tag.setTextColor(row.tagColor);
            tag.setVisibility(!category.isEmpty() && !f.directory && !compact?View.VISIBLE:View.GONE);
            check.setVisibility(selecting?View.VISIBLE:View.GONE);
            check.setImageDrawable(u.icon(row.selected?SELECT:UNSELECT,row.selected?u.accent:u.muted,22));
            check.setContentDescription((row.selected?"Deselect ":"Select ")+f.name);
            check.setOnClickListener(v -> events.select(f));
            menu.setVisibility(selecting?View.GONE:View.VISIBLE);
            menu.setContentDescription("Options for "+f.name);
            menu.setOnClickListener(v -> events.actions(f));
            favorite.setVisibility(selecting||f.directory||narrow?View.GONE:View.VISIBLE);
            if(!f.id.equals(lastId)) {
                favorite.animate().cancel();
                favorite.setScaleX(1); favorite.setScaleY(1);
            }
            lastId=f.id;
            favorite.setSelected(row.favorite);
            favorite.setImageDrawable(u.icon(HEART,row.favorite?u.accent:u.muted,22));
            favorite.setBackground(u.touch(row.favorite?u.active:0));
            favorite.setContentDescription((row.favorite?"Remove favorite ":"Add favorite ")+f.name);
            favorite.setOnClickListener(v -> {
                v.setScaleX(.72f); v.setScaleY(.72f);
                v.animate().scaleX(1).scaleY(1).setDuration(260)
                        .setInterpolator(new android.view.animation.OvershootInterpolator()).start();
                events.favorite(f);
            });
            progress.setVisibility(f.directory?View.GONE:View.VISIBLE);
            progress.setProgress(row.done?100:row.progress);
        }
        String size(Item f) {
            return f.size<0?"Size unknown":android.text.format.Formatter.formatShortFileSize(u.host,f.size);
        }
    }
}
