package com.study.pwjarvis;

import android.graphics.Color;
import android.view.*;
import android.widget.*;
import androidx.recyclerview.widget.*;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;
import com.study.pwjarvis.PdfIndex.Item;
import com.study.pwjarvis.PdfCatalog.Row;
import java.util.*;
import static com.study.pwjarvis.DocumentUi.*;

/** Fast scrolling and checked-range gestures use positions in the displayed diff, never a later scan. */
final class DocumentList extends FrameLayout {
    interface Listener {
        int collapsibleHeight();
        void scroll(boolean collapse);
        void range(List<Item> items,boolean remove);
        String bubble(Row row);
    }
    final RecyclerView list;
    final GridLayoutManager layout;
    final SwipeRefreshLayout swipe;
    final DocumentUi u;
    final PdfCards cards;
    final Listener listener;
    final FrameLayout handle;
    final TextView bubble;
    final LinearLayout empty;
    final ImageView art;
    final TextView hint;
    final Button retry;
    int anchor=-1, end=-1;
    boolean remove, jumping, selecting, collapsed;
    private int distance, hiddenHeight;
    List<Row> snapshot;

    DocumentList(DocumentUi u,PdfCards cards,Listener listener,Runnable refresh) {
        super(u.host);
        this.u=u; this.cards=cards; this.listener=listener;
        list=new RecyclerView(u.host);
        layout=new GridLayoutManager(u.host,1);
        list.setLayoutManager(layout);
        list.setAdapter(cards);
        list.setClipToPadding(false);
        list.setPadding(0,u.dp(2),0,u.dp(10));
        if(list.getItemAnimator() instanceof SimpleItemAnimator)
            ((SimpleItemAnimator)list.getItemAnimator()).setSupportsChangeAnimations(false);
        swipe=new SwipeRefreshLayout(u.host);
        swipe.setColorSchemeColors(u.accent);
        swipe.setProgressBackgroundColorSchemeColor(u.panel);
        swipe.addView(list);
        swipe.setOnRefreshListener(refresh::run);
        addView(swipe,FILL,FILL);
        empty=u.column();
        empty.setGravity(Gravity.CENTER);
        art=new ImageView(u.host);
        empty.addView(art,u.dp(52),u.dp(52));
        hint=u.label("",15,u.muted);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(u.dp(12),u.dp(12),u.dp(12),u.dp(12));
        empty.addView(hint);
        retry=new Button(u.host);
        retry.setAllCaps(false);
        retry.setBackground(u.touch(u.active));
        retry.setTextColor(u.accent);
        retry.setPadding(u.dp(18),0,u.dp(18),0);
        retry.setMinHeight(u.dp(48));
        empty.addView(retry,WRAP,WRAP);
        empty.setVisibility(GONE);
        addView(empty,new LayoutParams(FILL,FILL));
        bubble=u.label("",16,u.text);
        bubble.setPadding(u.dp(12),u.dp(8),u.dp(12),u.dp(8));
        bubble.setBackground(u.shape(u.raised,12,u.border));
        bubble.setVisibility(GONE);
        LayoutParams b=new LayoutParams(WRAP,WRAP,Gravity.END);
        b.setMarginEnd(u.dp(44));
        addView(bubble,b);
        handle=new FrameLayout(u.host);
        View thumb=new View(u.host);
        thumb.setBackground(u.shape(u.accent,4,0));
        LayoutParams t=new LayoutParams(u.dp(6),u.dp(36),Gravity.END|Gravity.CENTER_VERTICAL);
        t.setMarginEnd(u.dp(2));
        handle.addView(thumb,t);
        handle.setVisibility(GONE);
        handle.setContentDescription("Fast scroll through documents");
        handle.setFocusable(true);
        handle.setOnClickListener(v->list.scrollToPosition(0));
        handle.setOnTouchListener(this::jump);
        addView(handle,new LayoutParams(u.dp(48),u.dp(48),Gravity.END));
        list.addOnScrollListener(new RecyclerView.OnScrollListener(){
            @Override public void onScrollStateChanged(RecyclerView rv,int state) {
                if(state==RecyclerView.SCROLL_STATE_DRAGGING) distance=0;
                if(state!=RecyclerView.SCROLL_STATE_IDLE) return;
                // Resizing the list under a finger changes the next touch's local Y.
                // Commit at most once, after both dragging and flinging have stopped.
                int travel=distance;
                distance=0;
                if(jumping || anchor>=0 || selecting) return;
                if(!rv.canScrollVertically(-1)) setCollapsed(false);
                else if(travel>u.dp(76)) settleHeader(true);
                else if(travel< -u.dp(28)) settleHeader(false);
            }
            @Override public void onScrolled(RecyclerView rv,int dx,int dy) {
                updateHandle();
                if(jumping || anchor>=0 || selecting) return;
                if(rv.getScrollState()==RecyclerView.SCROLL_STATE_IDLE) {
                    // Also restore the header after a tab, filter or fast-scroll jump to the top.
                    if(!rv.canScrollVertically(-1)) setCollapsed(false);
                    return;
                }
                if(dy==0) return;
                if((distance>0)!=(dy>0)) distance=0;
                distance+=dy;
            }
        });
        list.addOnItemTouchListener(new RecyclerView.SimpleOnItemTouchListener(){
            @Override public boolean onInterceptTouchEvent(RecyclerView rv, MotionEvent ev) {
                if(ev.getActionMasked()==MotionEvent.ACTION_DOWN) finishRange();
                if(anchor<0) return false;
                if(ev.getActionMasked()==MotionEvent.ACTION_MOVE) { moveRange(ev); return true; }
                if(ev.getActionMasked()!=MotionEvent.ACTION_DOWN) finishRange();
                return false;
            }
            @Override public void onTouchEvent(RecyclerView rv,MotionEvent ev) {
                if(ev.getActionMasked()==MotionEvent.ACTION_MOVE) moveRange(ev);
                else finishRange();
            }
        });
    }

    // Keep the same document under the same screen coordinate as the viewport resizes.
    // At the very beginning there may not be enough content above it to fill the gap.
    private void settleHeader(boolean collapse) {
        if(collapsed==collapse) return;
        int first=layout.findFirstVisibleItemPosition();
        View row=layout.findViewByPosition(first);
        if(row==null) return;
        if(collapse) {
            hiddenHeight=listener.collapsibleHeight();
            if(hiddenHeight<=0 || list.computeVerticalScrollOffset()<=hiddenHeight) return;
        }
        android.graphics.Rect bounds=new android.graphics.Rect();
        layout.getDecoratedBoundsWithMargins(row,bounds);
        int offset=bounds.top-list.getPaddingTop()+(collapse?hiddenHeight:-hiddenHeight);
        layout.scrollToPositionWithOffset(first,offset);
        setCollapsed(collapse);
    }

    void setCollapsed(boolean value) {
        distance=0;
        if (collapsed==value) return;
        collapsed=value;
        listener.scroll(value);
    }
    void startRange(Item file,boolean remove) {
        // A recycled row can request a new gesture after its item was filtered out.
        // Never keep an earlier anchor or a stale snapshot in that case.
        finishRange();
        if(file==null || file.directory || file.id==null || file.id.isEmpty()) return;
        List<Row> displayed=cards.getCurrentList();
        for(int i=0;i<displayed.size();i++) {
            Row row=displayed.get(i);
            Item candidate=row==null?null:row.file;
            if(candidate==null || candidate.directory || !file.id.equals(candidate.id)) continue;
            snapshot=displayed;
            anchor=end=i;
            this.remove=remove;
            list.requestDisallowInterceptTouchEvent(true);
            return;
        }
    }
    void moveRange(MotionEvent e) {
        if(anchor<0) return;
        // An async filter/sort may replace the displayed list during a gesture.
        // Cancel rather than selecting unrelated rows at the old positions.
        if(snapshot!=cards.getCurrentList()) {
            finishRange();
            return;
        }
        View child=list.findChildViewUnder(e.getX(),e.getY());
        if(child==null) return;
        int position=list.getChildAdapterPosition(child);
        if(position<0 || position>=snapshot.size() || position==end) return;
        List<Item> range=new ArrayList<>();
        int step=position>end?1:-1;
        for(int i=end+step;i!=position+step;i+=step) {
            Row row=snapshot.get(i);
            Item item=row==null?null:row.file;
            if(item!=null && !item.directory && item.id!=null && !item.id.isEmpty()) range.add(item);
        }
        end=position;
        if(!range.isEmpty()) listener.range(range,remove);
        if(e.getY()<u.dp(32)) list.scrollBy(0,-u.dp(20));
        if(e.getY()>getHeight()-u.dp(32)) list.scrollBy(0,u.dp(20));
    }
    void finishRange() {
        if(anchor>=0) list.requestDisallowInterceptTouchEvent(false);
        anchor=end=-1;
        snapshot=null;
    }
    void updateHandle() {
        if(jumping) return;
        int total=cards.getItemCount(), first=layout.findFirstVisibleItemPosition();
        if(total<30 || first<0 || selecting || getHeight()<u.dp(100)) { handle.setVisibility(GONE); return; }
        int visible=Math.max(1,layout.findLastVisibleItemPosition()-first+1);
        handle.setVisibility(VISIBLE);
        float fraction=Math.min(1f,first/(float)Math.max(1,total-visible));
        handle.setTranslationY((getHeight()-u.dp(48))*fraction);
        handle.setAlpha(1);
        handle.removeCallbacks(hide);
        handle.postDelayed(hide,1500);
    }
    final Runnable hide=this::hideHandle;
    void hideHandle() { if(!jumping) handle.setVisibility(GONE); }
    boolean jump(View v,MotionEvent e) {
        if(e.getActionMasked()==MotionEvent.ACTION_UP || e.getActionMasked()==MotionEvent.ACTION_CANCEL) {
            jumping=false; bubble.setVisibility(GONE); updateHandle();
            if(!list.canScrollVertically(-1)) setCollapsed(false);
            return true;
        }
        // DiffUtil can publish a new list between adapter count and row lookup.
        // Use one immutable submitted-list snapshot for both position and bubble.
        List<Row> displayed=cards.getCurrentList();
        int count=displayed.size();
        if(count==0) {
            jumping=false;
            bubble.setVisibility(GONE);
            return false;
        }
        jumping=true;
        float travel=Math.max(1,getHeight()-u.dp(48));
        float y=Math.min(travel,Math.max(0,v.getTranslationY()+e.getY()-u.dp(24)));
        int pos=Math.round((count-1)*y/travel);
        Row selected=displayed.get(pos);
        // A malformed catalog row must not crash the fast-scroll gesture.
        // Keep navigation usable even when its bubble label is unavailable.
        String label=selected==null?null:listener.bubble(selected);
        bubble.setVisibility(label==null || label.isEmpty()?GONE:VISIBLE);
        bubble.setTranslationY(y);
        if(label!=null) bubble.setText(label);
        v.setTranslationY(y);
        layout.scrollToPositionWithOffset(pos,0);
        return true;
    }
    void empty(boolean show,boolean access,String message,String action,Runnable click) {
        empty.setVisibility(show?VISIBLE:GONE);
        if(!show) {
            // Do not retain a stale recovery callback after the empty state closes.
            retry.setOnClickListener(null);
            retry.setVisibility(GONE);
            return;
        }
        art.setImageDrawable(u.icon(access?FOLDER:SEARCH,u.accent,42));
        art.setVisibility(getHeight()>u.dp(170)?VISIBLE:GONE);
        hint.setText(message);
        // Empty states without a valid recovery action must never expose a dead button.
        boolean canRetry=action!=null && !action.isEmpty() && click!=null;
        retry.setText(action==null?"":action);
        retry.setVisibility(canRetry?VISIBLE:GONE);
        retry.setOnClickListener(canRetry?v->click.run():null);
    }
}
