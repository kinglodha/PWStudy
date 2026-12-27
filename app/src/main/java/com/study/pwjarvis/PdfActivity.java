package com.study.pwjarvis;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.text.TextUtils;
import android.graphics.Bitmap;
import android.net.Uri;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.drawable.Drawable;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.view.KeyEvent;
import android.os.Bundle;
import kotlinx.coroutines.Job;
import android.view.Gravity;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.os.Handler;
import android.os.Looper;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import java.util.List;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.graphics.drawable.GradientDrawable;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;

public class PdfActivity extends Activity {
    // PdfRenderSession owns PdfRenderer, its descriptor and the single rendering dispatcher.
    private PdfRenderSession renderer;
    private PdfReadingOptions comfort;
    private Job pageJob, previewJob, outlineJob;
    private ImageView preview;
    private View ruler;
    private boolean crop, spread, verticalDrag, dragging, autoScroll, opening=true;
    private int targetPage, requestedRotation;
    private float downX, downY;
    private final java.util.ArrayDeque<Integer> past=new java.util.ArrayDeque<>(), future=new java.util.ArrayDeque<>();
    private Bitmap renderedBitmap;
    private boolean ocrBusy;
    private ImageView image;
    private TextView pageLabel, snippet;
    private LinearLayout matchesBar;
    private int[] matches;
    private String[] snippets;
    private int matchIndex;
    private String query;
    private android.widget.Chronometer timer;
    private long elapsed;
    private boolean timing;
    private TextView documentTitle;
    private SeekBar pageSeek;
    private LinearLayout topBar;
    private HorizontalScrollView topScroll;
    private LinearLayout fixedHeader;
    private boolean minimalReader;
    private String documentId;
    private boolean savedFitSetting;
    private boolean tapEdges;
    private int pageIndex = 0;
    private int rotation = 0;
    private int themeMode = 0;
    private float zoom = 1f;
    private boolean fullscreen = false;
    private boolean fitWidth = false;
    private LinearLayout controls;
    private final Handler controlHandler = new Handler(Looper.getMainLooper());
    private boolean controlsVisible = true;
    private final Runnable hideControlsTask = () -> setControlsVisible(false);
    private ScaleGestureDetector scaleDetector;
    private GestureDetector gestureDetector;
    private final Matrix imageMatrix = new Matrix();
    private float baseScale = 1f;
    private float imageScale = 1f;
    private float offsetX = 0f;
    private float offsetY = 0f;
    private boolean matrixReady = false;
    private boolean restoreViewport;
    private float restoreCenterX = 0.5f;
    private float restoreCenterY = 0.5f;
    private float restoreZoom = 1f;
    private int activePointerId = MotionEvent.INVALID_POINTER_ID;
    private float lastTouchX;
    private float lastTouchY;
    private float lastScaleFocusX;
    private float lastScaleFocusY;
    private boolean hadMultiplePointers;
    private boolean gesturePannedX;
    private boolean gesturePannedY;
    private int dp(int v) { return (int)(v * getResources().getDisplayMetrics().density + 0.5f); }
    private int safeSavedInt(Bundle state, String key, int fallback) {
        if (state == null) return fallback;
        try { return state.getInt(key, fallback); }
        catch (RuntimeException malformed) {
            android.util.Log.w("TweakPdfReader", "Ignoring malformed saved integer: " + key, malformed);
            return fallback;
        }
    }

    private long safeSavedLong(Bundle state, String key, long fallback) {
        if (state == null) return fallback;
        try { return state.getLong(key, fallback); }
        catch (RuntimeException malformed) {
            android.util.Log.w("TweakPdfReader", "Ignoring malformed saved duration: " + key, malformed);
            return fallback;
        }
    }

    private boolean safeMinimalReaderPreference() {
        try { return getPreferences(MODE_PRIVATE).getBoolean("minimal_reader", true); }
        catch (RuntimeException malformed) {
            android.util.Log.w("TweakPdfReader", "Ignoring malformed reader preference: minimal_reader", malformed);
            return true;
        }
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        PdfToolbarLayout.applyReaderDefaults(this);
        savedFitSetting = PdfReaderSettings.fitWidth(this);
        fitWidth = savedFitSetting;
        themeMode = PdfReaderSettings.theme(this);
        if (state != null) {
            try {
                if (state.containsKey("pdf_viewport_zoom")
                        && state.containsKey("pdf_center_x")
                        && state.containsKey("pdf_center_y")
                        && state.containsKey("pdf_rotation")
                        && state.containsKey("pdf_fit_width")) {
                    float candidateZoom = state.getFloat("pdf_viewport_zoom", Float.NaN);
                    float candidateX = state.getFloat("pdf_center_x", Float.NaN);
                    float candidateY = state.getFloat("pdf_center_y", Float.NaN);
                    int candidateRotation = state.getInt("pdf_rotation", -1);
                    boolean candidateFitWidth = state.getBoolean("pdf_fit_width", fitWidth);
                    boolean validViewport = !Float.isNaN(candidateZoom) && !Float.isInfinite(candidateZoom)
                            && candidateZoom >= 0.5f && candidateZoom <= 64f
                            && !Float.isNaN(candidateX) && !Float.isInfinite(candidateX)
                            && candidateX >= 0f && candidateX <= 1f
                            && !Float.isNaN(candidateY) && !Float.isInfinite(candidateY)
                            && candidateY >= 0f && candidateY <= 1f
                            && candidateRotation >= 0 && candidateRotation < 360
                            && candidateRotation % 90 == 0;
                    if (validViewport) {
                        rotation = candidateRotation;
                        fitWidth = candidateFitWidth;
                        restoreZoom = candidateZoom;
                        restoreCenterX = candidateX;
                        restoreCenterY = candidateY;
                        restoreViewport = true;
                    }
                }
            } catch (RuntimeException malformedViewportState) {
                // Ignore malformed saved state and keep the reader's safe defaults.
                restoreViewport = false;
                rotation = 0;
                fitWidth = savedFitSetting;
                restoreZoom = 1f;
                restoreCenterX = 0.5f;
                restoreCenterY = 0.5f;
            }
        }
        minimalReader=safeMinimalReaderPreference();
        updateScreenAwake();
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        image = new ImageView(this);
        image.setBackgroundColor(Color.TRANSPARENT);
        image.setScaleType(ImageView.ScaleType.MATRIX);
        image.setAdjustViewBounds(false);
        image.setHapticFeedbackEnabled(false);
        root.addView(image, new FrameLayout.LayoutParams(-1, -1));
        image.addOnLayoutChangeListener((v, left, top, right, bottom,
                                         oldLeft, oldTop, oldRight, oldBottom) -> {
            int oldWidth = oldRight - oldLeft;
            int oldHeight = oldBottom - oldTop;
            if (right - left != oldWidth || bottom - top != oldHeight) {
                updateImageMatrix(oldWidth, oldHeight);
                if(comfort!=null) applyComfort();
            }
        });
        ruler = new View(this);
        ruler.setBackgroundColor(0x60ffce54);
        ruler.setVisibility(View.GONE);
        root.addView(ruler,new FrameLayout.LayoutParams(-1,dp(18)));
        preview = new ImageView(this);
        preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        preview.setBackgroundColor(0xee172435);
        preview.setPadding(dp(4),dp(4),dp(4),dp(4));
        preview.setVisibility(View.GONE);
        root.addView(preview,new FrameLayout.LayoutParams(dp(122),dp(158),Gravity.CENTER));
        topScroll = new HorizontalScrollView(this);
        topScroll.setHorizontalScrollBarEnabled(false);
        topScroll.setFillViewport(true);
        topScroll.setBackgroundColor(Color.TRANSPARENT);
        topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(7), dp(3), dp(7), dp(3));
        topScroll.addView(topBar, new FrameLayout.LayoutParams(-2, dp(54)));


        documentTitle = new TextView(this);
        documentTitle.setText("PDF Reader");
        documentTitle.setSingleLine(true);
        documentTitle.setEllipsize(TextUtils.TruncateAt.END);
        documentTitle.setGravity(Gravity.CENTER_VERTICAL);
        documentTitle.setTextColor(Color.WHITE);
        documentTitle.setTextSize(15);
        documentTitle.setMinWidth(0);
        documentTitle.setPadding(dp(8), 0, dp(6), 0);
        documentTitle.setOnLongClickListener(v -> {
            startActivity(new Intent(this, PdfToolbarEditorActivity.class));
            return true;
        });

        fixedHeader=new LinearLayout(this);
        fixedHeader.setGravity(Gravity.CENTER_VERTICAL);
        fixedHeader.setPadding(dp(4),dp(3),dp(4),dp(3));
        fixedHeader.setBackgroundColor(Color.TRANSPARENT);
        TextView back=overlayAction("‹","Back to previous screen",this::finish);
        fixedHeader.addView(back,new LinearLayout.LayoutParams(dp(48),dp(48)));
        timer=new android.widget.Chronometer(this);
        timer.setTextColor(Color.WHITE);
        timer.setTextSize(14);
        timer.setVisibility(View.GONE);
        timer.setContentDescription("Time spent reading this session");
        if(state!=null) elapsed=safeSavedLong(state,"active_reading_ms",0L);
        fixedHeader.addView(timer,new LinearLayout.LayoutParams(-2,dp(48)));
        fixedHeader.addView(documentTitle,new LinearLayout.LayoutParams(0,dp(46),1));
        fixedHeader.addView(topScroll,new LinearLayout.LayoutParams(dp(120),dp(48)));
        TextView theme=overlayAction("Theme ▾","Choose reading theme",this::showThemeChoices);
        theme.setTextSize(13);
        fixedHeader.addView(theme,new LinearLayout.LayoutParams(dp(80),dp(48)));
        TextView menu=overlayAction("⋮","Reader options",this::quickActions);
        fixedHeader.addView(menu,new LinearLayout.LayoutParams(dp(48),dp(48)));
        root.addView(fixedHeader,new FrameLayout.LayoutParams(-1,dp(54),Gravity.TOP));

        controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);
        controls.setPadding(dp(5), dp(5), dp(5), dp(5));
        controls.setBackgroundColor(Color.TRANSPARENT);
        root.addView(controls, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

        matchesBar=new LinearLayout(this);
        matchesBar.setGravity(Gravity.CENTER_VERTICAL);
        matchesBar.setBackgroundColor(0xf4152435);
        matchesBar.setVisibility(View.GONE);
        FrameLayout.LayoutParams matchLayout=new FrameLayout.LayoutParams(-1,-2,Gravity.TOP);
        matchLayout.topMargin=dp(58);
        root.addView(matchesBar,matchLayout);
        snippet=new TextView(this);
        snippet.setTextColor(Color.WHITE); snippet.setTextSize(14); snippet.setMaxLines(4);
        matchesBar.addView(overlayAction("‹","Previous match",()->match(-1)),dp(48),dp(48));
        matchesBar.addView(snippet,new LinearLayout.LayoutParams(0,-2,1));
        matchesBar.addView(overlayAction("›","Next match",()->match(1)),dp(48),dp(48));
        matchesBar.addView(overlayAction("×","Close matches",()->matchesBar.setVisibility(View.GONE)),dp(48),dp(48));

        pageLabel = new TextView(this);
        pageLabel.setTextColor(Color.WHITE);
        pageLabel.setGravity(Gravity.CENTER);
        pageLabel.setTextSize(14);
        pageSeek = new SeekBar(this);
        pageSeek.setContentDescription("Jump to page");
        pageSeek.setMax(0);
        pageSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seek, int value, boolean fromUser) {
                if (fromUser && renderer != null && !opening) {
                    if (!dragging) { showPage(value); return; }
                    pageLabel.setText((value + 1) + " / " + renderer.getPageCount());
                    if (previewJob != null) previewJob.cancel(null);
                    preview.setVisibility(View.INVISIBLE);
                    previewJob=renderer.render(value,dp(122),rotation,crop,false,(bitmap,error)->{
                        if(!dragging || pageSeek.getProgress()!=value || bitmap==null) return;
                        preview.setImageBitmap(bitmap);
                        preview.setVisibility(View.VISIBLE);
                    });
                }
            }
            @Override public void onStartTrackingTouch(SeekBar seek) {
                dragging=true; stopAuto();
                controlHandler.removeCallbacks(hideControlsTask);
            }
            @Override public void onStopTrackingTouch(SeekBar seek) {
                dragging=false;
                if(previewJob!=null) previewJob.cancel(null);
                preview.setVisibility(View.GONE);
                preview.setImageDrawable(null);
                if (renderer != null) showPage(seek.getProgress());
                scheduleControlsHide();
            }
        });
        rebuildToolbars();
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(getWindow(),false);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root,(view,insets)->{
            androidx.core.graphics.Insets safe=insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars()
                    |androidx.core.view.WindowInsetsCompat.Type.displayCutout());
            view.setPadding(safe.left,safe.top,safe.right,safe.bottom);
            return insets;
        });
        // Keep focus on the page when a hardware key takes Android out of touch mode.
        // Otherwise the first D-pad press may be consumed by focus traversal.
        image.setFocusableInTouchMode(true);
        setContentView(root);
        image.requestFocus();
        applyTheme(false);
        scheduleControlsHide();
        scaleDetector = new ScaleGestureDetector(this, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScaleBegin(ScaleGestureDetector detector) {
                hadMultiplePointers = true;
                lastScaleFocusX = detector.getFocusX();
                lastScaleFocusY = detector.getFocusY();
                return true;
            }
            @Override public boolean onScale(ScaleGestureDetector detector) {
                float focusX = detector.getFocusX();
                float focusY = detector.getFocusY();
                offsetX += focusX - lastScaleFocusX;
                offsetY += focusY - lastScaleFocusY;
                setZoomAt(zoom * detector.getScaleFactor(), focusX, focusY);
                lastScaleFocusX = focusX;
                lastScaleFocusY = focusY;
                return true;
            }
        });
        gestureDetector = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onSingleTapUp(MotionEvent e) {
                stopAuto();
                return true;
            }
            @Override public boolean onSingleTapConfirmed(MotionEvent e) {
                if(!hasWindowFocus()) return false;
                if(!crop && !spread && rotation==0 && renderedBitmap!=null && pageJob==null && matrixReady) {
                    float x=(e.getX()-offsetX)/(imageScale*renderedBitmap.getWidth());
                    float y=(e.getY()-offsetY)/(imageScale*renderedBitmap.getHeight());
                    PdfContents.Link link=renderer.link(pageIndex,x,y);
                    if(link!=null) {
                        link.follow(PdfActivity.this,PdfActivity.this::showPage);
                        return true;
                    }
                }
                if(!tapEdges) {
                    setControlsVisible(!controlsVisible);
                    scheduleControlsHide();
                    return true;
                }
                int width = image.getWidth();
                if (e.getX() < width * 0.25f) {
                    turn(-1);
                } else if (e.getX() >= width * 0.75f) {
                    turn(1);
                } else {
                    setControlsVisible(!controlsVisible);
                }
                scheduleControlsHide();
                return true;
            }
            @Override public boolean onDoubleTap(MotionEvent e) {
                setControlsVisible(true);
                if (zoom > 1.6f) setFitPage();
                else zoomColumn(e.getX(), e.getY());
                scheduleControlsHide();
                return true;
            }
            @Override public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (!PdfReaderSettings.swipeNavigation(PdfActivity.this) || e1 == null
                        || e2 == null || hadMultiplePointers) return false;
                float dx = e2.getX() - e1.getX();
                float dy = e2.getY() - e1.getY();
                if (Math.abs(dx) > dp(55) && Math.abs(dx) > Math.abs(dy)
                        && !gesturePannedX && !canPanX()) {
                    if (dx < 0) turn(1); else turn(-1);
                    return true;
                }
                if (Math.abs(dy) > dp(70) && Math.abs(dy) > Math.abs(dx)
                        && !gesturePannedY && !canPanY()) {
                    if (dy < 0) turn(1); else turn(-1);
                    return true;
                }
                return false;
            }
        });
        image.setOnTouchListener((v, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                stopAuto();
                verticalDrag=false;
                downX=event.getX(); downY=event.getY();
                hadMultiplePointers = false;
                gesturePannedX = false;
                gesturePannedY = false;
                activePointerId = event.getPointerId(0);
                lastTouchX = event.getX(0);
                lastTouchY = event.getY(0);
            } else if (action == MotionEvent.ACTION_POINTER_DOWN) {
                hadMultiplePointers = true;
            }
            scaleDetector.onTouchEvent(event);
            if (action == MotionEvent.ACTION_MOVE && event.getPointerCount() == 1
                    && !scaleDetector.isInProgress()) {
                int pointerIndex = event.findPointerIndex(activePointerId);
                if (pointerIndex >= 0) {
                    float x = event.getX(pointerIndex);
                    float y = event.getY(pointerIndex);
                    if(comfort!=null && comfort.enabled("lock") && !hadMultiplePointers
                            && Math.abs(y-downY)>dp(5) && Math.abs(y-downY)>1.7f*Math.abs(x-downX))
                        verticalDrag=true;
                    boolean panX = canPanX() && !verticalDrag;
                    boolean panY = canPanY();
                    if (panX || panY) {
                        if (panX) {
                            if (x != lastTouchX) gesturePannedX = true;
                            offsetX += x - lastTouchX;
                        }
                        if (panY) {
                            if (y != lastTouchY) gesturePannedY = true;
                            offsetY += y - lastTouchY;
                        }
                        applyImageMatrix();
                    }
                    lastTouchX = x;
                    lastTouchY = y;
                }
            } else if (action == MotionEvent.ACTION_POINTER_UP) {
                int liftedIndex = event.getActionIndex();
                int remainingIndex = liftedIndex == 0 ? 1 : 0;
                if (remainingIndex < event.getPointerCount()) {
                    activePointerId = event.getPointerId(remainingIndex);
                    lastTouchX = event.getX(remainingIndex);
                    lastTouchY = event.getY(remainingIndex);
                } else {
                    activePointerId = MotionEvent.INVALID_POINTER_ID;
                }
            }
            gestureDetector.onTouchEvent(event);
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                activePointerId = MotionEvent.INVALID_POINTER_ID;
            }
            return true;
        });

        try {
            Uri uri = getIntent().getData();
            if (uri != null && "content".equalsIgnoreCase(uri.getScheme())) {
                String local=getIntent().getStringExtra(PdfViewerLauncher.LOCAL_ID);
                documentId = local!=null && (getPackageName()+".provider").equals(uri.getAuthority())
                        ? local : uri.toString();
                documentTitle.setText("Opening PDF…");
                // Some providers grant only temporary access; persist it when offered.
                try { getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION); }
                catch (SecurityException | IllegalArgumentException ignored) {}
            } else {
                String path = getIntent().getStringExtra("file_path");
                if (path == null && uri != null && "file".equalsIgnoreCase(uri.getScheme()))
                    path = uri.getPath();
                if (path == null) throw new Exception("PDF path or URI missing");
                File file = new File(path);
                documentId = file.getAbsolutePath();
                documentTitle.setText(file.getName());

            }
            comfort=new PdfReadingOptions(this,documentId,this::applyComfort);
            renderer=new PdfRenderSession(this,documentId,true,
                    uri!=null && "content".equals(uri.getScheme())?uri.toString():documentId);
            pageLabel.setText("Opening…");
            renderer.open(error->{
                if(isFinishing() || isDestroyed()) return;
                if(error!=null) { openFailed(error); return; }
                if(uri!=null && "content".equalsIgnoreCase(uri.getScheme())) documentTitle.setText(displayName(uri));
                onDocumentReady(state);
            });
        } catch(Exception failure) { openFailed(failure); }
    }

    private void openFailed(Throwable failure) {
        PdfDiagnostics.failure(this,"Open",failure);
        Toast.makeText(this,failure instanceof SecurityException
                ? "Restricted PDF. Check the password or choose the file again."
                : "Could not open PDF. Check that the file is available and readable.",Toast.LENGTH_LONG).show();
        finish();
    }

    private void onDocumentReady(Bundle state) {
            opening=false;
            applyComfort();
            pageSeek.setMax(renderer.getPageCount() - 1);
            int initialPage = state == null
                    ? (PdfReaderSettings.rememberPage(this)
                        ? PdfReaderSettings.lastPage(this, documentId) : 0)
                    : safeSavedInt(state, "page", 0);
            if(state==null&&getIntent().hasExtra("initial_page"))initialPage=getIntent().getIntExtra("initial_page",initialPage);
            if(state==null && !getIntent().hasExtra("initial_page") && PdfReaderSettings.rememberPage(this)) {
                Bundle viewport=PdfViewport.load(this,documentId,initialPage);
                if(viewport!=null) {
                    restoreViewport=true;
                    restoreZoom=viewport.getFloat("pdf_viewport_zoom");
                    restoreCenterX=viewport.getFloat("pdf_center_x");
                    restoreCenterY=viewport.getFloat("pdf_center_y");
                    fitWidth=viewport.getBoolean("pdf_fit_width");
                    rotation=viewport.getInt("pdf_rotation");
                }
            }
            showPage(Math.max(0, Math.min(renderer.getPageCount() - 1, initialPage)));
    }

    /** Rebuild the visible toolbar using saved slot, order, size, color and label. */
    private void rebuildToolbars() {
        if (topBar == null || controls == null || pageSeek == null) return;
        topBar.removeAllViews();
        controls.removeAllViews();
        topScroll.setVisibility(minimalReader?View.GONE:View.VISIBLE);
        if(minimalReader){
            buildPagePanel();
            updatePageLabel();
            return;
        }
        List<String> topItems = PdfToolbarLayout.items(this, 0, false);
        boolean addedTitle = false;
        for (String id : topItems) {
            if (!addedTitle && "settings".equals(id)) {
                addDocumentTitle();
                addedTitle = true;
            }
            addConfiguredItem(topBar, id, true, topItems.size());
            if (!addedTitle && "back".equals(id)) {
                addDocumentTitle();
                addedTitle = true;
            }
        }
        if (!addedTitle) addDocumentTitle();

        for (int slot = 1; slot <= 4; slot++) {
            List<String> items = PdfToolbarLayout.items(this, slot, false);
            if (items.isEmpty()) continue;
            HorizontalScrollView scroller = new HorizontalScrollView(this);
            scroller.setFillViewport(true);
            scroller.setHorizontalScrollBarEnabled(false);
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumWidth(getResources().getDisplayMetrics().widthPixels - dp(10));
            for (String id : items) addConfiguredItem(row, id, false, items.size());
            scroller.addView(row, new FrameLayout.LayoutParams(-2, -2));
            LinearLayout.LayoutParams outer = new LinearLayout.LayoutParams(-1, -2);
            outer.bottomMargin = dp(2);
            controls.addView(scroller, outer);
        }
        updatePageLabel();
    }

    private TextView overlayAction(String label,String description,Runnable action){
        TextView item=new TextView(this);
        item.setText(label);item.setTextColor(Color.WHITE);item.setTextSize(22);
        item.setGravity(Gravity.CENTER);item.setContentDescription(description);
        item.setBackground(TweakControls.surface(this,0x66000000,Color.TRANSPARENT,24));
        item.setFocusable(true);
        item.setOnClickListener(v->{action.run();scheduleControlsHide();});
        return item;
    }

    /** Compact floating page navigation; no full-width toolbar covers the document. */
    private void buildPagePanel(){
        LinearLayout panel=new LinearLayout(this);
        panel.setGravity(Gravity.CENTER_VERTICAL);
        panel.setBackground(TweakControls.surface(this,0xa6000000,0x33ffffff,24));
        TextView previous=overlayAction("‹","Previous page",()->turn(-1));
        TextView next=overlayAction("›","Next page",()->turn(1));
        if(pageLabel.getParent() instanceof ViewGroup)((ViewGroup)pageLabel.getParent()).removeView(pageLabel);
        pageLabel.setTextSize(14);
        pageLabel.setContentDescription("Current page; tap to jump to another page");
        pageLabel.setFocusable(true);pageLabel.setOnClickListener(v->showJumpDialog());
        panel.addView(previous,new LinearLayout.LayoutParams(dp(48),dp(48)));
        panel.addView(pageLabel,new LinearLayout.LayoutParams(dp(88),dp(48)));
        panel.addView(next,new LinearLayout.LayoutParams(dp(48),dp(48)));
        LinearLayout.LayoutParams position=new LinearLayout.LayoutParams(-2,-2);
        position.gravity=Gravity.START;position.setMargins(dp(8),0,0,dp(12));
        if(pageSeek.getParent() instanceof ViewGroup) ((ViewGroup)pageSeek.getParent()).removeView(pageSeek);
        panel.addView(pageSeek,new LinearLayout.LayoutParams(0,dp(48),1));
        position.width=-1;
        position.setMargins(dp(8),0,dp(8),dp(12));
        controls.addView(panel,position);
    }

    private void showThemeChoices(){
        if(comfort==null) return;
        String[] choices={"Original","Warm paper","AMOLED · invert all","High contrast","Use global setting"};
        controlHandler.removeCallbacks(hideControlsTask);
        new AlertDialog.Builder(this).setTitle("Theme for this PDF")
            .setSingleChoiceItems(choices,themeMode,(dialog,index)->{
                comfort.theme(index);
                applyTheme(true);
                dialog.dismiss();
            }).setNegativeButton("Close",null).show();
    }

    private void addDocumentTitle() { /* The filename stays fixed outside the scrolling controls. */ }

    private void addConfiguredItem(LinearLayout row, String id, boolean top, int count) {
        if ("page_indicator".equals(id)) {
            if (pageLabel.getParent() instanceof ViewGroup)
                ((ViewGroup) pageLabel.getParent()).removeView(pageLabel);
            int height = itemHeight(id);
            pageLabel.setTextSize(PdfToolbarLayout.size(this, id) == 2 ? 16 : 14);
            LinearLayout.LayoutParams params = top
                    ? new LinearLayout.LayoutParams(dp(145), height)
                    : new LinearLayout.LayoutParams(0, height, 1f);
            row.addView(pageLabel, params);
            return;
        }
        if ("page_slider".equals(id)) {
            if (pageSeek.getParent() instanceof ViewGroup)
                ((ViewGroup) pageSeek.getParent()).removeView(pageSeek);
            LinearLayout.LayoutParams params = top
                    ? new LinearLayout.LayoutParams(dp(150), itemHeight(id))
                    : new LinearLayout.LayoutParams(0, itemHeight(id), 1f);
            row.addView(pageSeek, params);
            return;
        }

        Button button = new Button(this);
        button.setText(PdfToolbarLayout.label(this, id));
        button.setContentDescription(PdfToolbarLayout.name(id));
        button.setTextSize(PdfToolbarLayout.size(this, id) == 0 ? 11
                : PdfToolbarLayout.size(this, id) == 2 ? 15 : 12);
        button.setTextColor(Color.WHITE);
        button.setAllCaps(false);
        button.setMinWidth(dp(46));
        button.setPadding(dp(5), 0, dp(5), 0);
        button.setBackgroundTintList(null);
        button.setBackground(TweakControls.surface(this,Color.TRANSPARENT,
                PdfToolbarLayout.accent(this,id),28));
        button.setOnClickListener(clickAction(id));
        button.setHapticFeedbackEnabled(false);
        // Every control can jump directly to its editor by long-pressing it.
        button.setOnLongClickListener(v -> {
            startActivity(new Intent(this, PdfToolbarEditorActivity.class));
            return true;
        });
        LinearLayout.LayoutParams params = top
                ? new LinearLayout.LayoutParams(-2, itemHeight(id))
                : new LinearLayout.LayoutParams(0, itemHeight(id), 1f);
        params.setMargins(dp(2), dp(1), dp(2), dp(1));
        row.addView(button, params);
    }

    private int itemHeight(String id) {
        int size = PdfToolbarLayout.size(this, id);
        return dp(size == 0 ? 36 : size == 2 ? 50 : 42);
    }

    private View.OnClickListener clickAction(String id) {
        switch (id) {
            case "back": return v -> finish();
            case "settings": return v -> {
                Intent intent = new Intent(this, SettingsActivity.class);
                intent.putExtra("section", "pdf");
                startActivity(intent);
            };
            case "zoom_out": return v -> setZoom(zoom / 1.25f);
            case "zoom_reset": return v -> setZoom(1f);
            case "zoom_in": return v -> setZoom(zoom * 1.25f);
            case "fit_width": return v -> setFitWidth();
            case "fit_page": return v -> setFitPage();
            case "rotate": return v -> { rotatePage(); };
            case "go_to": return v -> showJumpDialog();
            case "full": return v -> toggleFullscreen();
            case "theme": return v -> cycleTheme();
            case "previous": return v -> turn(-1);
            case "next": return v -> turn(1);
            case "study_tools": return v -> openStudyTools();
            case "offline_ocr": return v -> showPageTools();
            default: return v -> {};
        }
    }

    private Button headerButton(String label,String description,Runnable action){
        Button b=new Button(this);b.setText(label);b.setContentDescription(description);
        TweakControls.button(b,false,true);
        b.setBackground(TweakControls.surface(this,Color.TRANSPARENT,0xff649afa,28));
        b.setTextSize(20);b.setOnClickListener(v->action.run());return b;
    }
    private String displayName(Uri uri){
        try(android.database.Cursor cursor=getContentResolver().query(uri,new String[]{android.provider.OpenableColumns.DISPLAY_NAME},null,null,null)){
            if(cursor!=null&&cursor.moveToFirst()&&!cursor.isNull(0))return cursor.getString(0);
        }catch(Exception ignored){}
        String path=uri.getLastPathSegment();
        if(path==null)return "PDF Document";
        int slash=path.lastIndexOf('/');return slash>=0?path.substring(slash+1):path;
    }
    private void goHome(){
        if(renderer!=null)PdfReaderSettings.savePage(this,documentId,pageIndex);
        startActivity(new Intent(this,MainActivity.class).putExtra("go_home",true).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP));
        finish();
    }
    private void quickActions(){
        if(renderer==null || opening || renderedBitmap==null)return;
        stopAuto();
        String[] actions={"Home","Back to PDF list","First page","Last page","Fit page","Fit width","Bookmark current page","Offline OCR","PDF study tools","Customize controls","Reader settings","Go to page","Rotate page","Fullscreen","Reading theme",minimalReader?"Show classic toolbar":"Use minimal reader","Named bookmarks",
            "Reading comfort and controls","Continuous scroll","Swipe horizontally","Page grid",
            "Previous location","Next location","Start auto-scroll","Reset viewer toolbars",
            "Share page as image","Print current page","Find in PDF","Report a PDF problem",
            "Annotate this page","Annotations summary","Chapter tabs","Table of contents"};
        int[] order={17,18,19,20,32,31,29,30,27,21,22,23,4,5,6,16,7,8,25,26,11,12,13,14,15,9,24,10,2,3,1,0,28};
        String[] rows=new String[order.length];
        for(int i=0;i<rows.length;i++) rows[i]=actions[order[i]];
        new AlertDialog.Builder(this).setTitle("Reader actions").setItems(rows,(d,selected)->{
            int n=order[selected];
            switch(n){
                case 0:goHome();break;
                case 1:startActivity(new Intent(this,PdfManagerActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP));finish();break;
                case 2:showPage(0);break;
                case 3:showPage(renderer.getPageCount()-1);break;
                case 4:setFitPage();break;
                case 5:setFitWidth();break;
                case 6:PdfStudyStorage.toggleBookmark(this,documentId,pageIndex);Toast.makeText(this,PdfStudyStorage.isBookmarked(this,documentId,pageIndex)?"Page bookmarked":"Bookmark removed",Toast.LENGTH_SHORT).show();break;
                case 7:showPageTools();break;
                case 8:openStudyTools();break;
                case 9:startActivity(new Intent(this,PdfToolbarEditorActivity.class));break;
                case 10:startActivity(new Intent(this,SettingsActivity.class).putExtra("section","pdf"));break;
                case 11:showJumpDialog();break;
                case 12:rotatePage();break;
                case 13:toggleFullscreen();break;
                case 14:showThemeChoices();break;
                case 15:minimalReader=!minimalReader;getPreferences(MODE_PRIVATE).edit().putBoolean("minimal_reader",minimalReader).apply();pageLabel.setOnClickListener(null);rebuildToolbars();break;
                case 16:showNamedBookmarks();break;
                case 17:comfort.show();break;
                case 18:case 19:case 20:
                    new PdfBrowse(this,renderer,pageIndex,n-18,rotation,crop,image.getColorFilter(),this::showPage);
                    break;
                case 21:history(-1);break;
                case 22:history(1);break;
                case 23:startAuto();break;
                case 24:
                    new AlertDialog.Builder(this).setTitle("Reset viewer toolbars?")
                        .setMessage("Your reading position, notes and bookmarks will stay saved.")
                        .setPositiveButton("Reset",(x,y)->{
                            PdfToolbarLayout.resetAll(this);
                            PdfToolbarLayout.applyReaderDefaults(this);
                            minimalReader=true;
                            getPreferences(MODE_PRIVATE).edit().putBoolean("minimal_reader",true).apply();
                            rebuildToolbars();
                        }).setNegativeButton("Cancel",null).show();
                    break;
                case 25:PdfPageOutput.share(this,renderedBitmap,pageIndex);break;
                case 26:PdfPageOutput.print(this,renderedBitmap,pageIndex);break;
                case 27:findInPdf();break;
                case 28:PdfPageOutput.feedback(this,pageIndex);break;
                case 29:
                    startActivityForResult(new Intent(this,PdfMarkupActivity.class)
                        .putExtra("document_id",documentId).putExtra("page",pageIndex),711);
                    break;
                case 30:showAnnotationSummary();break;
                case 31:showSections();break;
                case 32:
                    if(outlineJob!=null) outlineJob.cancel(null);
                    Toast.makeText(this,"Reading outline…",Toast.LENGTH_SHORT).show();
                    outlineJob=renderer.outline(entries->{
                        if(!isFinishing() && !isDestroyed()) PdfContents.show(this,entries,this::showPage);
                    });
                    break;
            }
        }).setNegativeButton("Close",null).show();
    }

    /** Named bookmarks are separate from legacy quick-toggle bookmarks. */
    /** Search and manage offline bookmarks without changing the PDF or toolbar layout. */
    private void showAnnotationSummary() {
        android.content.Context app=getApplicationContext();
        String id=documentId;
        int count=renderer.getPageCount();
        new Thread(()->{
            try {
                List<PdfInk.Entry> entries=PdfInk.summary(app,id,count);
                runOnUiThread(()->{
                    if(isDestroyed() || isFinishing()) return;
                    if(entries.isEmpty()) {
                        Toast.makeText(this,"No saved annotations yet",Toast.LENGTH_SHORT).show();
                        return;
                    }
                    android.widget.ArrayAdapter<PdfInk.Entry> rows=new android.widget.ArrayAdapter<>(
                            this,android.R.layout.simple_list_item_1,entries);
                    new AlertDialog.Builder(this).setTitle("Annotations · "+entries.size())
                            .setAdapter(rows,(d,n)->showPage(entries.get(n).page)).setNegativeButton("Close",null).show();
                });
            } catch(Exception | OutOfMemoryError error) {
                runOnUiThread(()->Toast.makeText(app,"Annotation summary unavailable",Toast.LENGTH_SHORT).show());
            }
        },"pdf-mark-summary").start();
    }

    private void showSections() {
        List<PdfBookmarks.Entry> chapters=new java.util.ArrayList<>();
        List<String> labels=new java.util.ArrayList<>();
        labels.add("Add or edit this page · choose § Section");
        for(PdfBookmarks.Entry entry:PdfBookmarks.list(this,documentId)) if(entry.label==6) {
            chapters.add(entry);
            labels.add((entry.page+1)+"   "+entry.title);
        }
        new AlertDialog.Builder(this).setTitle("Chapter tabs")
                .setItems(labels.toArray(new String[0]),(dialog,n)->{
                    if(n>0) { showPage(chapters.get(n-1).page); return; }
                    String name=null;
                    for(PdfBookmarks.Entry e:PdfBookmarks.list(this,documentId)) if(e.page==pageIndex) name=e.title;
                    editNamedBookmark(pageIndex,name,"",true);
                }).setNegativeButton("Close",null).show();
    }

    private void showNamedBookmarks() {
        showNamedBookmarksFiltered("");
    }

    private void showNamedBookmarksFiltered(String query) {
        if (renderer == null || documentId == null || isFinishing()) return;
        final String filter = query == null ? "" : query.trim().toLowerCase(java.util.Locale.ROOT);
        final List<PdfBookmarks.Entry> matches = new java.util.ArrayList<>();
        for (PdfBookmarks.Entry entry : PdfBookmarks.list(this, documentId)) {
            if (filter.isEmpty() || entry.title.toLowerCase(java.util.Locale.ROOT).contains(filter)
                    || String.valueOf(entry.page + 1).contains(filter)) {
                matches.add(entry);
            }
        }
        String[] labels = new String[matches.size() + 3];
        labels[0] = "＋ Save current page " + (pageIndex + 1);
        labels[1] = "⌕ Search bookmarks" + (filter.isEmpty() ? "" : " · " + query);
        labels[2] = "⇄ Backup / restore bookmarks";
        for (int i = 0; i < matches.size(); i++) {
            PdfBookmarks.Entry entry = matches.get(i);
            labels[i + 3] = (entry.label==0?"":PdfBookmarks.LABELS[entry.label]+" · ")+"Page " + (entry.page + 1) + " · " + entry.title;
        }
        new AlertDialog.Builder(this)
                .setTitle("Named PDF bookmarks (" + matches.size() + " shown)")
                .setItems(labels, (dialog, selected) -> {
                    if (selected == 0) {
                        editNamedBookmark(pageIndex, null, query);
                    } else if (selected == 1) {
                        EditText searchBox = new EditText(this);
                        searchBox.setSingleLine(true);
                        searchBox.setHint("Title or page number");
                        searchBox.setText(query);
                        int padding = (int) (16 * getResources().getDisplayMetrics().density);
                        searchBox.setPadding(padding, padding, padding, padding);
                        new AlertDialog.Builder(this).setTitle("Find a bookmark")
                                .setView(searchBox)
                                .setNegativeButton("Cancel", (d, which) ->
                                        showNamedBookmarksFiltered(query))
                                .setNeutralButton("Show all", (d, which) ->
                                        showNamedBookmarksFiltered(""))
                                .setPositiveButton("Search", (d, which) ->
                                        showNamedBookmarksFiltered(searchBox.getText().toString()))
                                .show();
                    } else {
                        if (selected == 2) showBookmarkBackupOptions(query);
                        else showNamedBookmarkActions(matches.get(selected - 3), query);
                    }
                })
                .setNegativeButton("Close", null)
                .show();
    }

    /** Share only bookmark metadata, never the private PDF bytes or access URI. */
    private void showBookmarkBackupOptions(String query) {
        if (documentId == null || renderer == null || isFinishing()) return;
        new AlertDialog.Builder(this).setTitle("Bookmark backup")
                .setItems(new String[]{"Share bookmark backup", "Restore from pasted JSON"},
                        (dialog, choice) -> {
                            if (choice == 0) {
                                String backup = PdfBookmarks.exportJson(this, documentId);
                                Intent send = new Intent(Intent.ACTION_SEND);
                                send.setType("application/json");
                                send.putExtra(Intent.EXTRA_SUBJECT, "TWEAK PDF bookmarks");
                                send.putExtra(Intent.EXTRA_TEXT, backup);
                                try {
                                    startActivity(Intent.createChooser(send, "Share bookmark backup"));
                                } catch (android.content.ActivityNotFoundException missing) {
                                    Toast.makeText(this, "No sharing app available",
                                            Toast.LENGTH_LONG).show();
                                }
                            } else {
                                restoreNamedBookmarkBackup(query);
                            }
                        })
                .setNegativeButton("Back", (dialog, which) ->
                        showNamedBookmarksFiltered(query)).show();
    }

    /** Validate all records and pages before asking to replace existing notes. */
    private void restoreNamedBookmarkBackup(String query) {
        if (renderer == null || documentId == null || isFinishing()) return;
        EditText input = new EditText(this);
        input.setHint("Paste a TWEAK bookmark JSON backup");
        input.setMinLines(4);
        input.setMaxLines(10);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        new AlertDialog.Builder(this).setTitle("Restore named bookmarks")
                .setMessage("This replaces named bookmarks for the open PDF only. "
                        + "Your PDF pages and quick bookmarks are unchanged.")
                .setView(input)
                .setNegativeButton("Cancel", (dialog, which) ->
                        showNamedBookmarksFiltered(query))
                .setPositiveButton("Validate backup", (dialog, validateButton) -> {
                    String json = input.getText().toString();
                    try {
                        if (json.length() > 200_000)
                            throw new org.json.JSONException("Backup exceeds 200 KB");
                        org.json.JSONArray array = new org.json.JSONArray(json);
                        if (array.length() > 500)
                            throw new org.json.JSONException("Too many bookmarks");
                        java.util.HashSet<Integer> pages = new java.util.HashSet<>();
                        for (int i = 0; i < array.length(); i++) {
                            org.json.JSONObject item = array.getJSONObject(i);
                            int page = item.getInt("page");
                            if (page < 0 || page >= renderer.getPageCount()
                                    || !pages.add(page))
                                throw new org.json.JSONException("Invalid or duplicate page at entry "
                                        + (i + 1));
                        }
                        new AlertDialog.Builder(this)
                                .setTitle("Replace named bookmarks?")
                                .setMessage("Validated " + array.length()
                                        + " bookmarks. Existing named bookmarks for this PDF "
                                        + "will be replaced. This cannot be undone.")
                                .setNegativeButton("Keep existing", (d, which) ->
                                        showNamedBookmarksFiltered(query))
                                .setPositiveButton("Restore", (d, which) -> {
                                    boolean saved;
                                    try {
                                        saved = PdfBookmarks.importJson(this, documentId, json);
                                    } catch (org.json.JSONException invalid) {
                                        saved = false;
                                    }
                                    Toast.makeText(this, saved ? "Bookmarks restored"
                                            : "Restore failed; check your backup",
                                            Toast.LENGTH_LONG).show();
                                    showNamedBookmarksFiltered("");
                                }).show();
                    } catch (org.json.JSONException invalid) {
                        new AlertDialog.Builder(this).setTitle("Invalid bookmark backup")
                                .setMessage(invalid.getMessage() == null
                                        ? "Backup could not be parsed" : invalid.getMessage())
                                .setPositiveButton("OK", (d, which) ->
                                        restoreNamedBookmarkBackup(query)).show();
                    }
                }).show();
    }

    private void editNamedBookmark(int pageNumber, String existingTitle, String query) {
        editNamedBookmark(pageNumber,existingTitle,query,false);
    }

    private void editNamedBookmark(int pageNumber, String existingTitle, String query,boolean section) {
        if (renderer == null || pageNumber < 0 || pageNumber >= renderer.getPageCount()) {
            Toast.makeText(this, "Page is unavailable", Toast.LENGTH_SHORT).show();
            return;
        }
        EditText title = new EditText(this);
        title.setSingleLine(true);
        title.setHint("Bookmark title");
        title.setText(existingTitle == null ? "Page " + (pageNumber + 1) : existingTitle);
        title.setSelectAllOnFocus(true);
        LinearLayout form=new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20),0,dp(20),0);
        form.addView(title);
        android.widget.Spinner label=new android.widget.Spinner(this);
        android.widget.ArrayAdapter<String> choices=new android.widget.ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item,PdfBookmarks.LABELS);
        choices.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        label.setAdapter(choices); label.setContentDescription("Bookmark label");
        for(PdfBookmarks.Entry entry:PdfBookmarks.list(this,documentId))
            if(entry.page==pageNumber) label.setSelection(entry.label);
        if(section) label.setSelection(6);
        form.addView(label,-1,dp(48));
        new AlertDialog.Builder(this)
                .setTitle((existingTitle == null ? "Save" : "Rename")
                        + " bookmark · page " + (pageNumber + 1))
                .setView(form)
                .setNegativeButton("Cancel", (d, which) -> showNamedBookmarksFiltered(query))
                .setPositiveButton("Save", (d, which) -> {
                    boolean saved = PdfBookmarks.save(this, documentId, pageNumber,
                            title.getText().toString(),label.getSelectedItemPosition());
                    Toast.makeText(this, saved ? "Bookmark saved" :
                            "Unable to save bookmark", Toast.LENGTH_SHORT).show();
                    showNamedBookmarksFiltered(query);
                }).show();
    }

    private void showNamedBookmarkActions(PdfBookmarks.Entry entry, String query) {
        if (renderer == null || isFinishing()) return;
        new AlertDialog.Builder(this)
                .setTitle("Page " + (entry.page + 1) + " · " + entry.title)
                .setItems(new String[]{"Go to page", "Rename bookmark", "Delete bookmark"},
                        (dialog, action) -> {
                            if (action == 0) {
                                if (entry.page < renderer.getPageCount()) showPage(entry.page);
                                else Toast.makeText(this, "Bookmark page is outside this PDF",
                                        Toast.LENGTH_LONG).show();
                            } else if (action == 1) {
                                editNamedBookmark(entry.page, entry.title, query);
                            } else {
                                new AlertDialog.Builder(this)
                                        .setTitle("Delete bookmark?")
                                        .setMessage(entry.title + " · Page " + (entry.page + 1)
                                                + "\\nThe PDF file will not be changed.")
                                        .setNegativeButton("Keep", (d, which) ->
                                                showNamedBookmarksFiltered(query))
                                        .setPositiveButton("Delete", (d, which) -> {
                                            boolean removed = PdfBookmarks.remove(
                                                    this, documentId, entry.page);
                                            Toast.makeText(this, removed ? "Bookmark deleted" :
                                                    "Bookmark not found", Toast.LENGTH_SHORT).show();
                                            showNamedBookmarksFiltered(query);
                                        }).show();
                            }
                        })
                .setNegativeButton("Back", (d, which) -> showNamedBookmarksFiltered(query))
                .show();
    }

    /** Open offline document tools without changing the existing PDF reader state. */
    private void openStudyTools() {
        if (documentId == null || renderer == null) return;
        Intent tools = new Intent(this, PdfStudyToolsActivity.class);
        tools.putExtra("document_id", documentId);
        tools.putExtra("page_index", pageIndex);
        tools.putExtra("page_count", renderer.getPageCount());
        if(getIntent().getData()!=null&&"content".equals(getIntent().getData().getScheme()))tools.setData(getIntent().getData()).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try{startActivityForResult(tools,710);}catch(RuntimeException e){android.util.Log.e("TweakReader","PDF tools failed to launch",e);Toast.makeText(this,"Unable to open PDF tools",Toast.LENGTH_LONG).show();}
    }

    @Override @SuppressWarnings("deprecation")
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if(requestCode==711 && resultCode==RESULT_OK && renderer!=null) {
            renderer.refreshMarks(this::renderPage);
            return;
        }
        if (requestCode == 710 && resultCode == RESULT_OK && data != null && renderer != null) {
            int target = data.getIntExtra("go_to_page", -1);
            matches=data.getIntArrayExtra("matches");
            snippets=data.getStringArrayExtra("snippets");
            query=data.getStringExtra("query");
            if(matches!=null && snippets!=null && matches.length>0 && matches.length==snippets.length) {
                matchIndex=data.getIntExtra("match_index",0);
                match(0);
            } else if (target>=0 && target<renderer.getPageCount()) {
                matchesBar.setVisibility(View.GONE); showPage(target);
            }
        }
    }

    private void match(int change) {
        if(matches==null || matches.length==0) return;
        matchIndex=(matchIndex+matches.length+change)%matches.length;
        snippet.setText(PdfTextReader.hits((matchIndex+1)+"/"+matches.length+"  ·  "+snippets[matchIndex],query));
        matchesBar.setVisibility(View.VISIBLE);
        showPage(matches[matchIndex]);
    }

    private void scheduleControlsHide() {
        controlHandler.removeCallbacks(hideControlsTask);
        int seconds = PdfReaderSettings.controlsDelay(this);
        if (controlsVisible && seconds > 0)
            controlHandler.postDelayed(hideControlsTask, seconds * 1000L);
    }
    private void setControlsVisible(boolean visible) {
        controlsVisible = visible;
        if (controls != null) controls.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (fixedHeader != null) fixedHeader.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (!visible) controlHandler.removeCallbacks(hideControlsTask);
    }

    private void setZoom(float value) {
        setZoomAt(value, image.getWidth() / 2f, image.getHeight() / 2f);
    }

    private void setZoomAt(float value, float focusX, float focusY) {
        fitWidth = false;
        if (!matrixReady) {
            zoom = Math.max(0.5f, Math.min(4f, value));
            return;
        }
        Drawable drawable = image.getDrawable();
        float widthZoom = image.getWidth() / (float) drawable.getIntrinsicWidth() / baseScale;
        float nextZoom = Math.max(0.5f, Math.min(Math.max(4f, widthZoom), value));
        float factor = nextZoom / zoom;
        offsetX = focusX - (focusX - offsetX) * factor;
        offsetY = focusY - (focusY - offsetY) * factor;
        zoom = nextZoom;
        imageScale = baseScale * zoom;
        applyImageMatrix();
        updatePageLabel();
    }

    private void setFitWidth() {
        fitWidth = true;
        zoom = 1f;
        matrixReady = false;
        updateImageMatrix(0, 0);
    }

    private void setFitPage() {
        fitWidth = false;
        zoom = 1f;
        matrixReady = false;
        updateImageMatrix(0, 0);
    }

    // Scale is relative to Fit Page. Keeping the same document point at the
    // viewport center avoids jumps when fullscreen changes the available size.
    private void updateImageMatrix(int oldWidth, int oldHeight) {
        if (image == null || image.getDrawable() == null) return;
        Drawable drawable = image.getDrawable();
        int drawableWidth = drawable.getIntrinsicWidth();
        int drawableHeight = drawable.getIntrinsicHeight();
        int viewWidth = image.getWidth();
        int viewHeight = image.getHeight();
        if (drawableWidth <= 0 || drawableHeight <= 0 || viewWidth <= 0 || viewHeight <= 0) return;

        boolean preserveCenter = matrixReady && oldWidth > 0 && oldHeight > 0;
        float centerX = preserveCenter ? (oldWidth / 2f - offsetX) / imageScale : drawableWidth / 2f;
        float centerY = preserveCenter ? (oldHeight / 2f - offsetY) / imageScale : drawableHeight / 2f;
        baseScale = Math.min(viewWidth / (float) drawableWidth, viewHeight / (float) drawableHeight);
        if (fitWidth) zoom = viewWidth / (float) drawableWidth / baseScale;
        else if (restoreViewport) {
            float widthZoom=viewWidth/(float)drawableWidth/baseScale;
            zoom=Math.max(0.5f,Math.min(Math.max(4f,widthZoom),restoreZoom));
        }
        imageScale = baseScale * zoom;
        if (restoreViewport) {
            offsetX = viewWidth / 2f - restoreCenterX * drawableWidth * imageScale;
            offsetY = viewHeight / 2f - restoreCenterY * drawableHeight * imageScale;
            restoreViewport = false;
        } else if (preserveCenter) {
            offsetX = viewWidth / 2f - centerX * imageScale;
            offsetY = viewHeight / 2f - centerY * imageScale;
        } else {
            offsetX = (viewWidth - drawableWidth * imageScale) / 2f;
            offsetY = fitWidth && drawableHeight * imageScale > viewHeight
                    ? 0f : (viewHeight - drawableHeight * imageScale) / 2f;
        }
        matrixReady = true;
        applyImageMatrix();
        updatePageLabel();
    }

    private boolean canPanX() {
        if (!matrixReady || image.getDrawable() == null) return false;
        return image.getDrawable().getIntrinsicWidth() * imageScale > image.getWidth() + 0.5f;
    }

    private boolean canPanY() {
        if (!matrixReady || image.getDrawable() == null) return false;
        return image.getDrawable().getIntrinsicHeight() * imageScale > image.getHeight() + 0.5f;
    }

    private void applyImageMatrix() {
        if (!matrixReady || image.getDrawable() == null) return;
        Drawable drawable = image.getDrawable();
        float contentWidth = drawable.getIntrinsicWidth() * imageScale;
        float contentHeight = drawable.getIntrinsicHeight() * imageScale;
        int viewWidth = image.getWidth();
        int viewHeight = image.getHeight();
        offsetX = contentWidth <= viewWidth ? (viewWidth - contentWidth) / 2f
                : Math.max(viewWidth - contentWidth, Math.min(0f, offsetX));
        offsetY = contentHeight <= viewHeight ? (viewHeight - contentHeight) / 2f
                : Math.max(viewHeight - contentHeight, Math.min(0f, offsetY));
        imageMatrix.setValues(new float[]{imageScale, 0f, offsetX, 0f, imageScale, offsetY, 0f, 0f, 1f});
        image.setImageMatrix(imageMatrix);
    }

    private void toggleFullscreen() {
        fullscreen = !fullscreen;
        if (fullscreen) getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
    }

    private void showJumpDialog() {
        if (renderer == null || opening) return;
        EditText input = new EditText(this);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        input.setHint("Page number (1-" + renderer.getPageCount() + ")");
        new AlertDialog.Builder(this).setTitle("Go to page").setView(input)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Go", (d, w) -> {
                    try {
                        int target = Integer.parseInt(input.getText().toString().trim()) - 1;
                        if (target < 0 || target >= renderer.getPageCount()) {
                            Toast.makeText(this, "Page number out of range", Toast.LENGTH_SHORT).show();
                        } else showPage(target);
                    } catch (Exception e) {
                        Toast.makeText(this, "Enter a valid page number", Toast.LENGTH_SHORT).show();
                    }
                }).show();
    }

    private void cycleTheme() {
        if(comfort==null) return;
        comfort.theme((themeMode+1)%4);
        applyTheme(true);
    }

    private void applyTheme(boolean animate) {
        if(image==null || comfort==null) return;
        themeMode=comfort.theme();
        image.animate().cancel();
        image.setColorFilter(comfort.filter(themeMode));
        if(animate && (android.os.Build.VERSION.SDK_INT<26 || android.animation.ValueAnimator.areAnimatorsEnabled())) {
            image.setAlpha(.55f);
            image.animate().alpha(1f).setDuration(180).start();
        } else image.setAlpha(1f);
    }

    private void applyComfort() {
        if(comfort==null) return;
        comfort.brightness();
        tapEdges=PdfReaderSettings.tapEdges(this);
        updateScreenAwake();
        applyTheme(false);
        ruler.setVisibility(comfort.enabled("ruler")?View.VISIBLE:View.GONE);
        ruler.setTranslationY((image.getHeight()-dp(18))*comfort.value("line",50,100)/100f);
        android.content.res.Configuration cfg=getResources().getConfiguration();
        boolean pair=comfort.enabled("spread") && (cfg.orientation==android.content.res.Configuration.ORIENTATION_LANDSCAPE
                || cfg.smallestScreenWidthDp>=600);
        if(crop!=comfort.enabled("crop") || pair!=spread) {
            crop=comfort.enabled("crop"); spread=pair;
            if(renderedBitmap!=null) renderPage();
        }
    }

    private final Runnable nightCheck=new Runnable() {
        @Override public void run() {
            if(comfort!=null && comfort.enabled("night")) applyTheme(false);
            controlHandler.postDelayed(this,60000);
        }
    };

    private void updatePageLabel() {
        if (renderer == null || pageLabel == null || dragging || opening) return;
        pageLabel.setText(minimalReader?(pageIndex+1)+"/"+renderer.getPageCount():
                "Page "+(pageIndex+1)+" / "+renderer.getPageCount()+"  •  "+Math.round(zoom*100f)+"%");
    }

    private void updateScreenAwake() {
        if (PdfReaderSettings.keepAwake(this))
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    @Override protected void onResume() {
        super.onResume();
        if(timer!=null) {
            try { timing=getSharedPreferences("pwstudy_pdf_settings",MODE_PRIVATE).getBoolean("session_timer",false); }
            catch(ClassCastException invalid) { timing=false; }
            timer.setVisibility(timing?View.VISIBLE:View.GONE);
            if(timing) {timer.setBase(android.os.SystemClock.elapsedRealtime()-elapsed);timer.start();}
        }
        tapEdges = PdfReaderSettings.tapEdges(this);
        applyComfort();
        controlHandler.removeCallbacks(nightCheck);
        controlHandler.postDelayed(nightCheck,60000);
        boolean preferredFit = PdfReaderSettings.fitWidth(this);
        if (savedFitSetting != preferredFit) {
            savedFitSetting = preferredFit;
            if (renderer != null) {
                if (preferredFit) setFitWidth();
                else setFitPage();
            } else fitWidth = preferredFit;
        }
        updateScreenAwake();
        rebuildToolbars();
        if (controlsVisible) {
            setControlsVisible(true);
            scheduleControlsHide();
        }
    }

    @Override protected void onPause() {
        stopAuto();
        controlHandler.removeCallbacks(nightCheck);
        if(timing && timer!=null) {
            timer.stop();
            elapsed=android.os.SystemClock.elapsedRealtime()-timer.getBase();
            timing=false;
        }
        if(renderer!=null && matrixReady) {
            Bundle position=new Bundle();
            capturePosition(position);
            PdfViewport.save(this,documentId,pageIndex,position);
        }
        super.onPause();
    }

    @Override protected void onStop() {
        if (renderedBitmap != null) PdfReaderSettings.flushPage(this, documentId, pageIndex);
        if(renderedBitmap!=null) PdfQuickAccess.update(this);
        super.onStop();
    }

    private void turn(int direction) {
        if(renderer==null || opening) return;
        int next=targetPage+direction*(spread?2:1);
        if(direction<0 && targetPage==1) next=0;
        showPage(next);
    }

    private void showPage(int index) { request(index,rotation,0); }
    private void renderPage() { request(pageIndex,rotation,0); }
    private void rotatePage() { request(targetPage,(requestedRotation+90)%360,0); }

    private void history(int direction) {
        java.util.ArrayDeque<Integer> stack=direction<0?past:future;
        if(!stack.isEmpty()) request(stack.peekLast(),rotation,direction);
        else Toast.makeText(this,"No more locations",Toast.LENGTH_SHORT).show();
    }

    private void request(int index,int degrees,int history) {
        if(renderer==null || opening || index<0 || index>=renderer.getPageCount()) return;
        if(matches!=null && matches.length>0 && matches[matchIndex]!=index) matchesBar.setVisibility(View.GONE);
        if(pageJob!=null) pageJob.cancel(null);
        targetPage=index;
        requestedRotation=degrees;
        int pixels=Math.max(1,getResources().getDisplayMetrics().widthPixels)*(spread?1:2);
        pageJob=renderer.render(index,pixels,degrees,crop,spread,(next,error)->{
            if(isFinishing() || isDestroyed()) return;
            pageJob=null;
            if(next==null || error!=null) {
                targetPage=pageIndex;
                requestedRotation=rotation;
                stopAuto();
                if(renderedBitmap==null) { openFailed(error==null?new IllegalStateException():error); return; }
                if(error!=null) PdfDiagnostics.failure(this,"Render",error);
                pageSeek.setProgress(pageIndex);
                updatePageLabel();
                Toast.makeText(this,"Could not render page "+(index+1)+". Your position is unchanged.",Toast.LENGTH_LONG).show();
                return;
            }
            boolean first=renderedBitmap==null;
            if(!first && pageIndex!=index) {
                if(history<0) { past.pollLast(); future.addLast(pageIndex); }
                else {
                    if(history>0) future.pollLast(); else future.clear();
                    past.addLast(pageIndex);
                    if(past.size()>128) past.removeFirst();
                }
            }
            rotation=degrees;
            pageIndex=index;
            renderedBitmap=next;
            image.setImageBitmap(next);
            image.setContentDescription("Page "+(index+1)+" of "+renderer.getPageCount());
            zoom=1f;
            matrixReady=false;
            updateImageMatrix(0,0);
            if(!dragging) pageSeek.setProgress(index);
            updatePageLabel();
            if(first) {
                PdfViewport.opened(this,documentId);
                PdfRecentHistory.record(this,documentId,documentTitle.getText().toString());
            }
            PdfReaderSettings.savePage(this,documentId,index);
            PdfReadingProgress.record(this,documentId,index,renderer.getPageCount());
            PdfDailyGoal.opened(this,documentId,index);
            if(autoScroll) scheduleAuto();
        });
    }

    // Use the surrounding white gutters to locate the tapped text column.
    private void zoomColumn(float x,float y) {
        Bitmap page=renderedBitmap;
        if(page==null || !matrixReady) return;
        int w=page.getWidth(), h=page.getHeight();
        int tap=Math.max(0,Math.min(w-1,Math.round((x-offsetX)/imageScale)));
        int mid=Math.max(0,Math.min(h-1,Math.round((y-offsetY)/imageScale)));
        int top=Math.max(0,mid-h/8),end=Math.min(h,mid+h/8);
        int left=tap,right=tap;
        int step=Math.max(1,w/450);
        for(int dx:new int[]{-step,step}) {
            int white=0;
            for(int col=tap;col>=0 && col<w;col+=dx) {
                boolean ink=false;
                for(int row=top;row<end;row+=Math.max(1,(end-top)/80)) {
                    int c=page.getPixel(col,row);
                    if(Color.red(c)<195 || Color.green(c)<195 || Color.blue(c)<195) { ink=true; break; }
                }
                white=ink?0:white+step;
                if(white>w/40) break;
                if(dx<0) left=col; else right=col;
            }
        }
        if(right-left<w/6 || right-left>.86f*w) { setZoomAt(2.5f,x,y); return; }
        setZoomAt(image.getWidth()/(baseScale*(right-left+w*.025f)),x,y);
        offsetX=(image.getWidth()-(left+right)*imageScale)/2f;
        applyImageMatrix();
    }

    private long pageStarted,lastFrame;
    private final Runnable scrollFrame=new Runnable() {
        @Override public void run() {
            if(!autoScroll || !matrixReady || pageJob!=null) return;
            long now=android.os.SystemClock.uptimeMillis();
            int speed=comfort.value("speed",35,100);
            if(!hasWindowFocus()) { stopAuto(); return; }
            if(canPanY() && offsetY+renderedBitmap.getHeight()*imageScale>image.getHeight()+1) {
                offsetY-=(10+speed*1.5f)*getResources().getDisplayMetrics().density*Math.min(64,now-lastFrame)/1000f;
                applyImageMatrix();
                pageStarted=now;
            } else if(now-pageStarted>(canPanY()?1100:15000-speed*120)) {
                if(pageIndex+(spread?2:1)>=renderer.getPageCount()) { stopAuto(); return; }
                turn(1);
                return;
            }
            lastFrame=now;
            image.postOnAnimation(this);
        }
    };

    private void startAuto() {
        if(!matrixReady) return;
        stopAuto();
        setFitWidth();
        setControlsVisible(false);
        autoScroll=true;
        scheduleAuto();
    }
    private void scheduleAuto() {
        image.removeCallbacks(scrollFrame);
        pageStarted=lastFrame=android.os.SystemClock.uptimeMillis();
        image.postDelayed(scrollFrame,350);
    }
    private void stopAuto() {
        autoScroll=false;
        if(image!=null) image.removeCallbacks(scrollFrame);
    }
    private void findInPdf() {
        Intent tools=new Intent(this,PdfStudyToolsActivity.class);
        tools.putExtra("document_id",documentId).putExtra("page_index",pageIndex)
                .putExtra("page_count",renderer.getPageCount()).putExtra("focus_query",true);
        startActivityForResult(tools,710);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if(renderer==null || opening || renderedBitmap==null) return super.dispatchKeyEvent(event);
        int key=event.getKeyCode();
        boolean volume=key==KeyEvent.KEYCODE_VOLUME_DOWN || key==KeyEvent.KEYCODE_VOLUME_UP;
        if(volume && !comfort.enabled("volume")) return super.dispatchKeyEvent(event);
        boolean down=event.getAction()==KeyEvent.ACTION_DOWN && event.getRepeatCount()==0;
        if(down) stopAuto();
        switch(key) {
            case KeyEvent.KEYCODE_F:
                if(!event.isCtrlPressed()) return super.dispatchKeyEvent(event);
                if(down) findInPdf();
                return true;
            case KeyEvent.KEYCODE_ESCAPE:
                if(down) { if(!controlsVisible) setControlsVisible(true); else finish(); }
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT: case KeyEvent.KEYCODE_PAGE_DOWN:
            case KeyEvent.KEYCODE_SPACE: case KeyEvent.KEYCODE_VOLUME_DOWN:
                if(down) turn(event.isShiftPressed()?-1:1);
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT: case KeyEvent.KEYCODE_PAGE_UP: case KeyEvent.KEYCODE_VOLUME_UP:
                if(down) turn(-1);
                return true;
            default: return super.dispatchKeyEvent(event);
        }
    }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if(level>=TRIM_MEMORY_RUNNING_LOW) {
            if(renderer!=null) renderer.trim();
            PdfCovers.clearMemory();
        }
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        out.putLong("active_reading_ms",timing?android.os.SystemClock.elapsedRealtime()-timer.getBase():elapsed);
        capturePosition(out);
        super.onSaveInstanceState(out);
    }

    private void capturePosition(Bundle out) {
        out.putInt("page", renderedBitmap==null?targetPage:pageIndex);
        out.putInt("pdf_rotation", rotation);
        out.putBoolean("pdf_fit_width", fitWidth);
        out.putFloat("pdf_viewport_zoom", zoom);
        if (matrixReady && image != null && image.getDrawable() != null && imageScale > 0f) {
            float width = image.getDrawable().getIntrinsicWidth() * imageScale;
            float height = image.getDrawable().getIntrinsicHeight() * imageScale;
            out.putFloat("pdf_center_x", Math.max(0f, Math.min(1f,
                    (image.getWidth() / 2f - offsetX) / Math.max(1f, width))));
            out.putFloat("pdf_center_y", Math.max(0f, Math.min(1f,
                    (image.getHeight() / 2f - offsetY) / Math.max(1f, height))));
        }
    }

    private void showPageTools() {
        if (ocrBusy) {
            Toast.makeText(this, "Recognition is already running", Toast.LENGTH_SHORT).show();
            return;
        }
        if (renderedBitmap == null || renderer == null) return;
        String[] options = {
                "English text (offline)",
                "Hindi / Devanagari text (offline)",
                "English text — enhance scanned page",
                "Hindi text — enhance scanned page"
        };
        new AlertDialog.Builder(this).setTitle("Page tools")
                .setItems(options, (dialog, index) -> recognizePage(
                        index == 1 || index == 3, index >= 2))
                .setNegativeButton("Cancel", null).show();
    }

    private void recognizePage(boolean hindi, boolean enhanced) {
        if (ocrBusy || renderedBitmap == null || renderedBitmap.isRecycled()) return;
        final Bitmap snapshot;
        try {
            // Snapshot independently so changing pages or closing the viewer is safe.
            int w = renderedBitmap.getWidth(), h = renderedBitmap.getHeight();
            float scale = Math.min(1f, 2200f / Math.max(w, h));
            snapshot = Bitmap.createBitmap(Math.max(1, Math.round(w * scale)),
                    Math.max(1, Math.round(h * scale)), Bitmap.Config.ARGB_8888);
            android.graphics.Canvas canvas = new android.graphics.Canvas(snapshot);
            canvas.drawBitmap(renderedBitmap, null,
                    new android.graphics.Rect(0, 0, snapshot.getWidth(), snapshot.getHeight()),
                    new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG));
        } catch (RuntimeException | OutOfMemoryError error) {
            Toast.makeText(this, "Not enough resources to scan this page", Toast.LENGTH_LONG).show();
            return;
        }
        final int scannedPage = pageIndex + 1;
        ocrBusy = true;
        Toast.makeText(this, "Reading page " + scannedPage + " offline…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            com.google.mlkit.vision.text.TextRecognizer client = null;
            try {
                if (enhanced) enhanceForOcr(snapshot);
                if (hindi) {
                    client = com.google.mlkit.vision.text.TextRecognition.getClient(
                            new com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions.Builder().build());
                } else {
                    client = com.google.mlkit.vision.text.TextRecognition.getClient(
                            com.google.mlkit.vision.text.latin.TextRecognizerOptions.DEFAULT_OPTIONS);
                }
                final com.google.mlkit.vision.text.TextRecognizer recognizer = client;
                recognizer.process(com.google.mlkit.vision.common.InputImage.fromBitmap(snapshot, 0))
                        .addOnCompleteListener(task -> {
                            try {
                                if (task.isSuccessful()) {
                                    finishOcr(scannedPage, task.getResult().getText(), null);
                                } else {
                                    finishOcr(scannedPage, null, task.getException());
                                }
                            } finally {
                                recognizer.close();
                                snapshot.recycle();
                            }
                        });
            } catch (RuntimeException | LinkageError | OutOfMemoryError error) {
                if (client != null) client.close();
                snapshot.recycle();
                runOnUiThread(() -> finishOcr(scannedPage, null, error));
            }
        }, "TweakPageOCR").start();
    }

    private static void enhanceForOcr(Bitmap image) {
        if (!org.opencv.android.OpenCVLoader.initLocal()) {
            throw new IllegalStateException("Document enhancement unavailable");
        }
        org.opencv.core.Mat source = new org.opencv.core.Mat();
        org.opencv.core.Mat gray = new org.opencv.core.Mat();
        org.opencv.core.Mat enhanced = new org.opencv.core.Mat();
        try {
            org.opencv.android.Utils.bitmapToMat(image, source);
            org.opencv.imgproc.Imgproc.cvtColor(source, gray,
                    org.opencv.imgproc.Imgproc.COLOR_RGBA2GRAY);
            if (gray.rows() < 31 || gray.cols() < 31) throw new IllegalArgumentException("Page too small for enhancement");
            org.opencv.imgproc.Imgproc.adaptiveThreshold(gray, enhanced, 255,
                    org.opencv.imgproc.Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C,
                    org.opencv.imgproc.Imgproc.THRESH_BINARY, 31, 12);
            org.opencv.imgproc.Imgproc.cvtColor(enhanced, source,
                    org.opencv.imgproc.Imgproc.COLOR_GRAY2RGBA);
            org.opencv.android.Utils.matToBitmap(source, image);
        } finally {
            source.release();
            gray.release();
            enhanced.release();
        }
    }

    private void finishOcr(int scannedPage, String text, Throwable error) {
        ocrBusy = false;
        if (isFinishing() || isDestroyed()) return;
        if (error != null) {
            android.util.Log.w("TweakOCR", "Page OCR failed", error);
            Toast.makeText(this, "Could not recognize this page. Try normal mode.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        if (text == null || text.trim().isEmpty()) {
            Toast.makeText(this, "No readable text found", Toast.LENGTH_LONG).show();
            return;
        }
        TextView output = new TextView(this);
        output.setText(text);
        output.setTextIsSelectable(true);
        output.setPadding(24, 16, 24, 16);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(output);
        new AlertDialog.Builder(this).setTitle("Recognized text • page " + scannedPage)
                .setView(scroll)
                .setPositiveButton("Copy text", (dialog, which) -> {
                    android.content.ClipboardManager clipboard =
                            (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    if (clipboard != null) {
                        clipboard.setPrimaryClip(android.content.ClipData.newPlainText(
                                "Tweak PDF page " + scannedPage, text));
                        Toast.makeText(this, "Text copied", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Close", null).show();
    }

    @Override protected void onDestroy() {
        controlHandler.removeCallbacks(hideControlsTask);
        controlHandler.removeCallbacksAndMessages(null);
        try { if (renderer != null) renderer.close(); } catch (Exception ignored) {}

        image.setImageDrawable(null);

        renderedBitmap = null;
        super.onDestroy();
    }
}

