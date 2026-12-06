package com.study.pwjarvis;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadataRetriever;
import android.media.audiofx.AudioEffect;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.media3.common.MediaItem;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.Tracks;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.TrackSelectionParameters;
import java.util.ArrayList;
import java.util.List;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.PlayerView;
import androidx.media3.ui.AspectRatioFrameLayout;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Local video playback; the Activity owns the player, never a WebView. */
public class PlayerActivity extends Activity {
    private static final String KEY_POSITION = "position";
    private static final String KEY_PLAY = "play";
    private static final String KEY_SPEED = "speed";
    private static final String KEY_MUTED = "muted";
    private static final String KEY_REPEAT = "repeat";
    private static final String KEY_NIGHT = "night";
    private static final String KEY_LOCKED = "locked";
    private static final String KEY_SLEEP_DEADLINE = "sleep_deadline";
    private static final String KEY_SUBTITLE_ENABLED = "subtitle_enabled";
    private static final String KEY_SUBTITLE_LANGUAGE = "subtitle_language";
    private static final String KEY_AUDIO_LANGUAGE = "audio_language";
    private static final String KEY_SUBTITLE_EXPLICIT = "subtitle_explicit";
    private static final String KEY_AUDIO_EXPLICIT = "audio_explicit";
    private static final String KEY_ROTATION_OVERRIDE = "rotation_override";
    private ExoPlayer player;
    private PlayerView playerView;
    private LinearLayout actionRow;
    private View nightShade;
    private Button lockButton;
    private Button floatingRotate;
    private FrameLayout playerRoot;
    private static final String PREF_ROTATE_X = "floating_rotate_x";
    private static final String PREF_ROTATE_Y = "floating_rotate_y";
    private static final long ROTATE_LONG_PRESS_MS = 550L;
    private static final String CONTROL_PREFS = "tweak_player_controls_v1";
    private static final String ROTATE_ALPHA = "rotate_alpha";
    private boolean locked;
    private boolean night;
    private boolean muted;
    private boolean resumePlay = true;
    private long resumePosition;
    private float speed = 1f;
    private int repeatMode = Player.REPEAT_MODE_OFF;
    private long sleepDeadlineElapsed;
    private PlaybackException lastPlaybackError;
    private long bufferingSinceElapsed;
    private long lastStablePlaybackPosition;
    private boolean manualRetryInProgress;
    private AlertDialog bufferingDialog;
    private boolean bufferingWarningDismissed;
    private static final long BUFFERING_WARNING_MS = 20_000L;
    private final Runnable bufferingWarning = () -> {
        if (player != null && player.getPlaybackState() == Player.STATE_BUFFERING
                && bufferingSinceElapsed > 0L
                && android.os.SystemClock.elapsedRealtime() - bufferingSinceElapsed >= BUFFERING_WARNING_MS) {
            if (!isFinishing() && !isDestroyed() && !manualRetryInProgress
                    && !bufferingWarningDismissed && bufferingDialog == null) {
                bufferingDialog = new AlertDialog.Builder(PlayerActivity.this)
                        .setTitle("Lecture is still loading")
                        .setMessage("The video has been buffering for 20 seconds. "
                                + "Retry reconnects without resetting your lecture position.")
                        .setPositiveButton("Retry", (dialog, which) -> retryPlayback())
                        .setNegativeButton("Keep waiting", (dialog, which) ->
                                bufferingWarningDismissed = true)
                        .create();
                bufferingDialog.setOnCancelListener(dialog -> bufferingWarningDismissed = true);
                bufferingDialog.setOnDismissListener(dialog -> bufferingDialog = null);
                bufferingDialog.show();
            }
        }
    };
    private boolean subtitleSelectionExplicit;
    private boolean subtitleEnabled = true;
    private boolean audioSelectionExplicit;
    private String selectedSubtitleLanguage;
    private String selectedAudioLanguage;
    private String videoPath;
    private Uri videoUri;
    private Uri mediaIdentity;
    private int rotationOverride = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService work = Executors.newSingleThreadExecutor();
    private final Runnable checkpointTask = new Runnable() {
        @Override public void run() {
            if (player != null && player.isPlaying()) {
                savePlaybackPosition();
                handler.postDelayed(this, 15_000L);
            }
        }
    };
    private final Runnable sleepAction = () -> {
        sleepDeadlineElapsed = 0L;
        if (player != null) player.pause();
        resumePlay = false;
        toast("Sleep timer finished; playback paused");
    };

    private boolean historyPlayed;

    private int dp(int n) {
        return (int) (n * getResources().getDisplayMetrics().density + .5f);
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        // Keep the display awake only while actively playing video.
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        // Do not force an orientation at startup: users can rotate without a
        // forced activity restart or losing ExoPlayer state.
        videoPath = getIntent().getStringExtra("file_path");
        videoUri = getIntent().getData();
        if (videoUri == null && (videoPath == null || !new File(videoPath).isFile())) {
            toast("Video file not found. Open it from your PWStudy library.");
            finish();
            return;
        }
        mediaIdentity = videoUri != null ? videoUri : Uri.fromFile(new File(videoPath));
        if (state == null) {
            resumePosition = LectureProgressStore.read(this, mediaIdentity);
        } else {
            resumePosition = state.getLong(KEY_POSITION, 0L);
            resumePlay = state.getBoolean(KEY_PLAY, true);
            speed = state.getFloat(KEY_SPEED, 1f);
            muted = state.getBoolean(KEY_MUTED, false);
            repeatMode = state.getInt(KEY_REPEAT, Player.REPEAT_MODE_OFF);
            night = state.getBoolean(KEY_NIGHT, false);
            locked = state.getBoolean(KEY_LOCKED, false);
            sleepDeadlineElapsed = state.getLong(KEY_SLEEP_DEADLINE, 0L);
            subtitleEnabled = state.getBoolean(KEY_SUBTITLE_ENABLED, true);
            subtitleSelectionExplicit = state.getBoolean(KEY_SUBTITLE_EXPLICIT, false);
            audioSelectionExplicit = state.getBoolean(KEY_AUDIO_EXPLICIT, false);
            selectedSubtitleLanguage = state.getString(KEY_SUBTITLE_LANGUAGE);
            selectedAudioLanguage = state.getString(KEY_AUDIO_LANGUAGE);
            rotationOverride = state.getInt(KEY_ROTATION_OVERRIDE,
                    ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        }

        if (rotationOverride != ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) {
            try { setRequestedOrientation(rotationOverride); }
            catch (RuntimeException ignored) { rotationOverride = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED; }
        }
        FrameLayout root = new FrameLayout(this);
        playerRoot = root;
        root.setBackgroundColor(Color.BLACK);
        playerView = new PlayerView(this);
        playerView.setUseController(true);
        int savedResize = getPreferences(MODE_PRIVATE).getInt("video_resize_mode",
                AspectRatioFrameLayout.RESIZE_MODE_FIT);
        if (savedResize != AspectRatioFrameLayout.RESIZE_MODE_FIT
                && savedResize != AspectRatioFrameLayout.RESIZE_MODE_FILL
                && savedResize != AspectRatioFrameLayout.RESIZE_MODE_ZOOM) {
            savedResize = AspectRatioFrameLayout.RESIZE_MODE_FIT;
        }
        playerView.setResizeMode(savedResize);
        playerView.setControllerAutoShow(true);
        playerView.setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING);
        playerView.setKeepScreenOn(false);
        root.addView(playerView, new FrameLayout.LayoutParams(-1, -1));

        nightShade = new View(this);
        nightShade.setBackgroundColor(Color.BLACK);
        nightShade.setAlpha(night ? .33f : 0f);
        nightShade.setClickable(false);
        root.addView(nightShade, new FrameLayout.LayoutParams(-1, -1));

        HorizontalScrollView actionScroll = new HorizontalScrollView(this);
        actionScroll.setHorizontalScrollBarEnabled(false);
        actionScroll.setFillViewport(false);
        actionScroll.setBackgroundColor(Color.argb(75, 12, 16, 24));
        actionRow = new LinearLayout(this);
        actionRow.setGravity(Gravity.CENTER_VERTICAL);
        actionRow.setPadding(dp(6), dp(5), dp(6), dp(5));
        actionScroll.addView(actionRow, new HorizontalScrollView.LayoutParams(-2, -2));
        addAction("← Back", v -> finish());
        addAction("Speed", v -> selectSpeed());
        addAction("Restart", v -> restartLecture());
        addAction("−10s", v -> seekRelative(-10_000L));
        addAction("+30s", v -> seekRelative(30_000L));
        addAction("Retry", v -> retryPlayback());
        addAction("Offline videos", v -> OfflineVideoLibrary.showSaved(this));
        if (videoUri != null && "https".equalsIgnoreCase(videoUri.getScheme())) {
            addAction("Save offline", v -> OfflineVideoLibrary.offerDownload(this, videoUri));
        }
        addAction("Loop", v -> toggleLoop());
        addAction("Mute", v -> toggleMute());
        // Rotation uses the separate movable overlay.
        addAction("Screen", v -> selectResizeMode());
        addAction("Audio tracks", v -> selectTrack(C.TRACK_TYPE_AUDIO));
        addAction("Subtitles", v -> selectTrack(C.TRACK_TYPE_TEXT));
        addAction("Night", v -> toggleNight());
        addAction("Sleep", v -> selectSleepTimer());
        addAction("Screenshot", v -> saveScreenshot());
        addAction("Equalizer", v -> openEqualizer());
        addAction("Lock", v -> setLocked(true));
        FrameLayout.LayoutParams barParams = new FrameLayout.LayoutParams(
                -1, -2, Gravity.TOP);
        root.addView(actionScroll, barParams);
        installFloatingRotationButton(root);

        lockButton = new Button(this);
        lockButton.setText("Unlock");
        lockButton.setAllCaps(false);
        lockButton.setVisibility(View.GONE);
        lockButton.setOnClickListener(v -> setLocked(false));
        FrameLayout.LayoutParams lockParams = new FrameLayout.LayoutParams(
                dp(110), dp(55), Gravity.CENTER);
        root.addView(lockButton, lockParams);
        actionRow.setTag(actionScroll);
        setContentView(root);
        if (locked) setLocked(true);
        restoreSleepTimer();
        enterFullscreen();
    }

    /**
     * Small translucent rotation shortcut, independent of the scrollable tools.
     * Dragging changes its location without rotating the device. A tap rotates.
     * Coordinates are stored as fractions of the available parent area so the
     * shortcut stays reachable after switching between portrait and landscape.
     */
    private void installFloatingRotationButton(FrameLayout root) {
        floatingRotate = new Button(this);
        floatingRotate.setText("⟳");
        floatingRotate.setContentDescription("Rotate video. Drag to reposition; hold for transparency or reset.");
        floatingRotate.setTextSize(21);
        floatingRotate.setTextColor(Color.WHITE);
        floatingRotate.setAllCaps(false);
        floatingRotate.setPadding(0, 0, 0, 0);
        floatingRotate.setMinWidth(0);
        floatingRotate.setMinHeight(0);
        GradientDrawable background = new GradientDrawable();
        background.setColor(Color.argb(105, 24, 32, 44));
        background.setCornerRadius(dp(28));
        background.setStroke(dp(1), Color.argb(110, 255, 255, 255));
        floatingRotate.setBackground(background);
        floatingRotate.setElevation(dp(5));
        floatingRotate.setAlpha(getSharedPreferences(CONTROL_PREFS, MODE_PRIVATE).getFloat(ROTATE_ALPHA, .62f));
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(dp(48), dp(48));
        params.gravity = Gravity.TOP | Gravity.LEFT;
        root.addView(floatingRotate, params);
        root.post(this::restoreRotationShortcutPosition);
        root.addOnLayoutChangeListener((v, left, top, right, bottom,
                oldLeft, oldTop, oldRight, oldBottom) -> {
            if (right - left != oldRight - oldLeft
                    || bottom - top != oldBottom - oldTop) {
                // Preserve the fractional location after system bars, cutouts
                // and rotation change the usable player surface.
                root.post(this::restoreRotationShortcutPosition);
            }
        });
        floatingRotate.setOnTouchListener(new View.OnTouchListener() {
            private float downRawX, downRawY, downX, downY;
            private boolean dragging;
            private boolean longPressed;
            private final Runnable resetOnLongPress = () -> {
                if (dragging || floatingRotate == null) return;
                longPressed = true;
                showRotationShortcutOptions();
            };
            @Override public boolean onTouch(View v, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downRawX = event.getRawX();
                        downRawY = event.getRawY();
                        downX = v.getX();
                        downY = v.getY();
                        dragging = false;
                        longPressed = false;
                        handler.removeCallbacks(resetOnLongPress);
                        handler.postDelayed(resetOnLongPress, ROTATE_LONG_PRESS_MS);
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = event.getRawX() - downRawX;
                        float dy = event.getRawY() - downRawY;
                        if (!dragging && Math.hypot(dx, dy) > dp(9)) {
                            dragging = true;
                            handler.removeCallbacks(resetOnLongPress);
                        }
                        if (dragging) {
                            v.setX(clamp(downX + dx, 0, Math.max(0, root.getWidth() - v.getWidth())));
                            v.setY(clamp(downY + dy, 0, Math.max(0, root.getHeight() - v.getHeight())));
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        handler.removeCallbacks(resetOnLongPress);
                        if (dragging) saveRotationShortcut();
                        else if (!longPressed) v.performClick();
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        handler.removeCallbacks(resetOnLongPress);
                        if (dragging) restoreRotationShortcutPosition();
                        return true;
                    default:
                        return false;
                }
            }
        });
        floatingRotate.setOnClickListener(v -> rotate());
        // performLongClick is also available to accessibility services and
        // hardware keyboards; touch long-press is handled above because this
        // custom drag listener consumes the full pointer sequence.
        floatingRotate.setOnLongClickListener(v -> {
            showRotationShortcutOptions();
            return true;
        });
    }

    private void showRotationShortcutOptions() {
        String[] labels = {"Very transparent", "Transparent", "Visible", "Reset position"};
        float[] values = {.25f, .55f, .85f};
        new AlertDialog.Builder(this).setTitle("Rotate button settings")
                .setItems(labels, (dialog, index) -> {
                    if (index == 3) { resetRotationShortcut(); return; }
                    if (floatingRotate != null) floatingRotate.setAlpha(values[index]);
                    getSharedPreferences(CONTROL_PREFS, MODE_PRIVATE).edit()
                            .putFloat(ROTATE_ALPHA, values[index]).apply();
                }).show();
    }

    private void resetRotationShortcut() {
        positionRotationShortcut(.88f, .72f);
        saveRotationShortcut();
        if (floatingRotate != null) {
            floatingRotate.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            floatingRotate.announceForAccessibility("Rotation button position reset");
        }
        toast("Rotation button position reset");
    }

    private void restoreRotationShortcutPosition() {
        if (playerRoot == null || floatingRotate == null || isFinishing() || isDestroyed()) return;
        positionRotationShortcut(
                getPreferences(MODE_PRIVATE).getFloat(PREF_ROTATE_X,
                        getSharedPreferences(CONTROL_PREFS, MODE_PRIVATE).getFloat("rotate_x", .88f)),
                getPreferences(MODE_PRIVATE).getFloat(PREF_ROTATE_Y,
                        getSharedPreferences(CONTROL_PREFS, MODE_PRIVATE).getFloat("rotate_y", .72f)));
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private void positionRotationShortcut(float x, float y) {
        if (floatingRotate == null || playerRoot == null) return;
        int availableX = Math.max(0, playerRoot.getWidth() - floatingRotate.getWidth());
        int availableY = Math.max(0, playerRoot.getHeight() - floatingRotate.getHeight());
        floatingRotate.setX(clamp(x, 0f, 1f) * availableX);
        floatingRotate.setY(clamp(y, 0f, 1f) * availableY);
    }

    private void saveRotationShortcut() {
        if (floatingRotate == null || playerRoot == null) return;
        float width = Math.max(1, playerRoot.getWidth() - floatingRotate.getWidth());
        float height = Math.max(1, playerRoot.getHeight() - floatingRotate.getHeight());
        getPreferences(MODE_PRIVATE).edit()
                .putFloat(PREF_ROTATE_X, clamp(floatingRotate.getX() / width, 0f, 1f))
                .putFloat(PREF_ROTATE_Y, clamp(floatingRotate.getY() / height, 0f, 1f))
                .apply();
    }

    private void addAction(String name, View.OnClickListener click) {
        Button button = new Button(this);
        button.setText(name);
        button.setAllCaps(false);
        button.setTextSize(12);
        button.setTextColor(Color.WHITE);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(dp(8), 0, dp(8), 0);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.rgb(30, 42, 61));
        bg.setCornerRadius(dp(16));
        button.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(46));
        lp.setMargins(dp(3), 0, dp(3), 0);
        actionRow.addView(button, lp);
        button.setOnClickListener(click);
    }

    @Override protected void onStart() {
        super.onStart();
        if ((videoPath == null && videoUri == null) || player != null) return;
        if (sleepDeadlineElapsed > 0L
                && sleepDeadlineElapsed <= android.os.SystemClock.elapsedRealtime()) {
            sleepDeadlineElapsed = 0L;
            resumePlay = false;
            handler.removeCallbacks(sleepAction);
        }
        try {
            player = new ExoPlayer.Builder(this).build();
            player.addListener(new Player.Listener() {
                @Override public void onIsPlayingChanged(boolean isPlaying) {
                    handler.removeCallbacks(checkpointTask);
                    if (isPlaying) {
                        historyPlayed = true;
                        savePlaybackPosition();
                        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                        handler.postDelayed(checkpointTask, 15_000L);
                    } else {
                        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                        savePlaybackPosition();
                    }
                }
                @Override public void onTracksChanged(Tracks tracks) {
                    // Media3 may discover tracks only after the lecture is prepared.
                    // The selector reads the current tracks when opened.
                }
                @Override public void onPlaybackStateChanged(int state) {
                    handler.removeCallbacks(bufferingWarning);
                    if (state == Player.STATE_BUFFERING) {
                        if (bufferingSinceElapsed == 0L) {
                            bufferingSinceElapsed = android.os.SystemClock.elapsedRealtime();
                            bufferingWarningDismissed = false;
                        }
                        handler.postDelayed(bufferingWarning, BUFFERING_WARNING_MS);
                    } else {
                        bufferingSinceElapsed = 0L;
                        bufferingWarningDismissed = false;
                        dismissBufferingDialog();
                    }
                    if (state == Player.STATE_READY) {
                        lastPlaybackError = null;
                        manualRetryInProgress = false;
                        lastStablePlaybackPosition = Math.max(0L, player.getCurrentPosition());
                    }
                    if (state == Player.STATE_ENDED) {
                        savePlaybackPosition();
                        handler.removeCallbacks(checkpointTask);
                        LectureProgressStore.clear(PlayerActivity.this, mediaIdentity);
                        resumePosition = 0L;
                        resumePlay = false;
                    }
                }
                @Override public void onPlayerError(PlaybackException error) {
                    handler.removeCallbacks(bufferingWarning);
                    bufferingSinceElapsed = 0L;
                    dismissBufferingDialog();
                    lastPlaybackError = error;
                    manualRetryInProgress = false;
                    if (player != null && player.getCurrentPosition() > 0L)
                        lastStablePlaybackPosition = player.getCurrentPosition();
                    getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    toast("Playback error: " + error.getErrorCodeName() + ". Tap Retry.");
                }
            });
            playerView.setPlayer(player);
            lastPlaybackError = null;
            player.setMediaItem(MediaItem.fromUri(mediaIdentity));
            restoreTrackPreferences();
            player.setRepeatMode(repeatMode);
            player.setPlaybackSpeed(speed);
            player.setVolume(muted ? 0f : 1f);
            player.prepare();
            if (resumePosition > 0) player.seekTo(resumePosition);
            lastStablePlaybackPosition = Math.max(0L, resumePosition);
            player.setPlayWhenReady(resumePlay);
        } catch (RuntimeException error) {
            toast("Player could not start: " + error.getMessage());
            releasePlayer();
        }
    }

    /** User-facing reset never deletes the media file or other lecture progress. */
    private void restartLecture() {
        LectureProgressStore.clear(this, mediaIdentity);
        resumePosition = 0L;
        resumePlay = true;
        if (player != null) {
            player.seekTo(0L);
            player.play();
        }
        toast("Lecture restarted from the beginning");
    }

    /** Keep seek operations inside the available media timeline. */
    private void seekRelative(long deltaMs) {
        if (player == null) {
            toast("Open a lecture before seeking");
            return;
        }
        long current = Math.max(0L, player.getCurrentPosition());
        long duration = player.getDuration();
        long target = Math.max(0L, current + deltaMs);
        if (duration > 0L && duration != androidx.media3.common.C.TIME_UNSET) {
            target = Math.min(target, Math.max(0L, duration - 250L));
        }
        player.seekTo(target);
        resumePosition = target;
        toast(deltaMs < 0 ? "Back 10 seconds" : "Forward 30 seconds");
    }

    /** Reconnect failed or indefinitely buffering media without restarting the Activity. */
    private void retryPlayback() {
        if (player == null || mediaIdentity == null) {
            toast("Player is unavailable; reopen this lecture");
            return;
        }
        int state = player.getPlaybackState();
        if (state != Player.STATE_IDLE && state != Player.STATE_BUFFERING
                && lastPlaybackError == null) {
            toast("Playback is already available");
            return;
        }
        if (manualRetryInProgress) {
            toast("Already retrying this lecture");
            return;
        }
        long target = player.getCurrentPosition();
        if (target <= 0L) target = lastStablePlaybackPosition;
        if (target <= 0L) target = resumePosition;
        target = Math.max(0L, target);
        handler.removeCallbacks(bufferingWarning);
        bufferingSinceElapsed = 0L;
        dismissBufferingDialog();
        bufferingWarningDismissed = false;
        manualRetryInProgress = true;
        boolean wasPlaying = player.getPlayWhenReady();
        try {
            player.setPlayWhenReady(false);
            player.stop();
            player.setMediaItem(MediaItem.fromUri(mediaIdentity));
            restoreTrackPreferences();
            player.prepare();
            if (target > 0L) player.seekTo(target);
            resumePosition = target;
            lastStablePlaybackPosition = target;
            // Respect a deliberately paused lecture even when retrying an error.
            player.setPlayWhenReady(wasPlaying);
            lastPlaybackError = null;
            toast("Reconnecting lecture at saved position");
        } catch (RuntimeException error) {
            manualRetryInProgress = false;
            toast("Retry failed: " + error.getMessage());
        }
    }

    private void selectSpeed() {
        final float[] values = {.5f, .75f, 1f, 1.25f, 1.5f, 1.75f, 2f};
        String[] labels = {"0.5×", "0.75×", "1×", "1.25×", "1.5×", "1.75×", "2×"};
        new AlertDialog.Builder(this).setTitle("Playback speed")
                .setSingleChoiceItems(labels, -1, (dialog, which) -> {
                    speed = values[which];
                    if (player != null) player.setPlaybackSpeed(speed);
                    dialog.dismiss();
                }).setNegativeButton("Cancel", null).show();
    }

    private void toggleLoop() {
        repeatMode = repeatMode == Player.REPEAT_MODE_ONE
                ? Player.REPEAT_MODE_OFF : Player.REPEAT_MODE_ONE;
        if (player != null) player.setRepeatMode(repeatMode);
        toast(repeatMode == Player.REPEAT_MODE_ONE ? "Loop enabled" : "Loop disabled");
    }

    private void toggleMute() {
        muted = !muted;
        if (player != null) player.setVolume(muted ? 0f : 1f);
        toast(muted ? "Muted" : "Sound on");
    }

    private void rotate() {
        int orientation = getResources().getConfiguration().orientation;
        try {
            rotationOverride = orientation == Configuration.ORIENTATION_LANDSCAPE
                    ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                    : ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE;
            setRequestedOrientation(rotationOverride);
        } catch (RuntimeException error) {
            rotationOverride = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
            toast("Screen rotation is not available on this device");
        }
    }

    /**
     * Fit keeps the full lecture frame visible; zoom crops black borders;
     * fill stretches only when explicitly selected. This selection is saved
     * without changing playback position, decoder or screen orientation.
     */
    private void selectResizeMode() {
        final int[] modes = {
                AspectRatioFrameLayout.RESIZE_MODE_FIT,
                AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
                AspectRatioFrameLayout.RESIZE_MODE_FILL
        };
        final String[] labels = {
                "Fit — entire frame visible",
                "Zoom — crop black borders",
                "Fill — stretch to screen"
        };
        int current = playerView.getResizeMode();
        int selected = 0;
        for (int i = 0; i < modes.length; i++) {
            if (modes[i] == current) {
                selected = i;
                break;
            }
        }
        new AlertDialog.Builder(this).setTitle("Video screen size")
                .setSingleChoiceItems(labels, selected, (dialog, which) -> {
                    int mode = modes[which];
                    playerView.setResizeMode(mode);
                    getPreferences(MODE_PRIVATE).edit()
                            .putInt("video_resize_mode", mode).apply();
                    dialog.dismiss();
                })
                .setNegativeButton("Cancel", null).show();
    }

    /**
     * Choose tracks actually advertised by the current lecture. A selector
     * cannot invent subtitles or alternate audio that are not in the media.
     * Each option maps to the exact Media3 group and track index.
     */
    private void restoreTrackPreferences() {
        if (player == null) return;
        TrackSelectionParameters.Builder params = player.getTrackSelectionParameters().buildUpon();
        if (subtitleSelectionExplicit) {
            params.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !subtitleEnabled);
            if (subtitleEnabled && selectedSubtitleLanguage != null)
                params.setPreferredTextLanguage(selectedSubtitleLanguage);
        }
        if (audioSelectionExplicit && selectedAudioLanguage != null)
            params.setPreferredAudioLanguage(selectedAudioLanguage);
        player.setTrackSelectionParameters(params.build());
    }

    private void selectTrack(int trackType) {
        if (player == null) {
            toast("Open a lecture before selecting tracks");
            return;
        }
        Tracks tracks = player.getCurrentTracks();
        List<TrackSelectionOverride> overrides = new ArrayList<>();
        List<Format> optionFormats = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        int checked = 0;
        boolean hasSelected = false;
        boolean disabled = player.getTrackSelectionParameters()
                .disabledTrackTypes.contains(trackType);
        labels.add(trackType == C.TRACK_TYPE_TEXT ? "Off — hide subtitles"
                : "Auto — use default audio");
        overrides.add(null);
        optionFormats.add(null);
        for (Tracks.Group group : tracks.getGroups()) {
            if (group.getType() != trackType) continue;
            for (int i = 0; i < group.length; i++) {
                if (!group.isTrackSupported(i)) continue;
                Format format = group.getTrackFormat(i);
                String language = format.language;
                if (language == null || language.isEmpty()
                        || "und".equalsIgnoreCase(language)) {
                    language = "Unknown language";
                } else {
                    Locale locale = Locale.forLanguageTag(language);
                    String name = locale.getDisplayLanguage();
                    if (!name.isEmpty()) language = name;
                }
                StringBuilder label = new StringBuilder(language);
                if (format.label != null && !format.label.isEmpty()) {
                    label.append(" • ").append(format.label);
                }
                if (trackType == C.TRACK_TYPE_AUDIO && format.channelCount > 0) {
                    label.append(" • ").append(format.channelCount).append(" channels");
                }
                if (format.bitrate > 0) {
                    label.append(" • ").append(format.bitrate / 1000).append(" kbps");
                }
                labels.add(label.toString());
                overrides.add(new TrackSelectionOverride(group.getMediaTrackGroup(), i));
                optionFormats.add(format);
                if (group.isTrackSelected(i)) {
                    checked = labels.size() - 1;
                    hasSelected = true;
                }
            }
        }
        if (labels.size() == 1) {
            toast(trackType == C.TRACK_TYPE_TEXT
                    ? "This lecture has no selectable subtitle tracks"
                    : "This lecture has no selectable audio tracks");
            return;
        }
        if (!hasSelected || disabled) checked = 0;
        String title = trackType == C.TRACK_TYPE_TEXT ? "Subtitle track" : "Audio track";
        new AlertDialog.Builder(this).setTitle(title)
                .setSingleChoiceItems(labels.toArray(new String[0]), checked,
                        (dialog, which) -> {
                            TrackSelectionParameters.Builder params =
                                    player.getTrackSelectionParameters().buildUpon()
                                            .clearOverridesOfType(trackType);
                            if (which == 0) {
                                params.setTrackTypeDisabled(trackType,
                                        trackType == C.TRACK_TYPE_TEXT);
                                if (trackType == C.TRACK_TYPE_TEXT) {
                                    subtitleSelectionExplicit = true;
                                    subtitleEnabled = false;
                                    selectedSubtitleLanguage = null;
                                } else {
                                    audioSelectionExplicit = false;
                                    selectedAudioLanguage = null;
                                }
                            } else {
                                params.setTrackTypeDisabled(trackType, false);
                                params.addOverride(overrides.get(which));
                                Format chosen = optionFormats.get(which);
                                if (trackType == C.TRACK_TYPE_TEXT) {
                                    subtitleSelectionExplicit = true;
                                    subtitleEnabled = true;
                                    selectedSubtitleLanguage = chosen == null ? null : chosen.language;
                                } else {
                                    audioSelectionExplicit = true;
                                    selectedAudioLanguage = chosen == null ? null : chosen.language;
                                }
                            }
                            player.setTrackSelectionParameters(params.build());
                            dialog.dismiss();
                            toast(which == 0 ? "Default track selection restored"
                                    : "Selected " + labels.get(which));
                        })
                .setNegativeButton("Cancel", null).show();
    }

    private void toggleNight() {
        night = !night;
        nightShade.setAlpha(night ? .33f : 0f);
        toast(night ? "Night mode on" : "Night mode off");
    }

    private void selectSleepTimer() {
        String[] choices = {"Off", "5 minutes", "15 minutes", "30 minutes", "60 minutes"};
        int[] minutes = {0, 5, 15, 30, 60};
        new AlertDialog.Builder(this).setTitle("Sleep timer")
                .setItems(choices, (dialog, which) -> {
                    handler.removeCallbacks(sleepAction);
                    int delay = minutes[which];
                    sleepDeadlineElapsed = delay == 0 ? 0L
                            : android.os.SystemClock.elapsedRealtime() + delay * 60_000L;
                    restoreSleepTimer();
                    toast(delay == 0 ? "Sleep timer off" : "Sleep timer: " + delay + " min");
                }).show();
    }

    /** Re-arm a pending timer after rotation, without extending its deadline. */
    private void restoreSleepTimer() {
        handler.removeCallbacks(sleepAction);
        if (sleepDeadlineElapsed <= 0L) return;
        long remaining = sleepDeadlineElapsed - android.os.SystemClock.elapsedRealtime();
        if (remaining <= 0L) {
            sleepDeadlineElapsed = 0L;
            if (player != null) player.pause();
            resumePlay = false;
            return;
        }
        handler.postDelayed(sleepAction, remaining);
    }

    private void openEqualizer() {
        if (player == null) return;
        Intent intent = new Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL);
        intent.putExtra(AudioEffect.EXTRA_AUDIO_SESSION, player.getAudioSessionId());
        intent.putExtra(AudioEffect.EXTRA_PACKAGE_NAME, getPackageName());
        intent.putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC);
        if (intent.resolveActivity(getPackageManager()) != null) {
            try { startActivity(intent); } catch (RuntimeException error) {
                toast("Equalizer unavailable");
            }
        } else toast("No system equalizer is installed");
    }

    private void saveScreenshot() {
        if (player == null || (videoPath == null && videoUri == null)) return;
        final long positionUs = player.getCurrentPosition() * 1000L;
        toast("Saving video frame…");
        if (work.isShutdown()) {
            toast("Screenshot unavailable while player is closing");
            return;
        }
        work.execute(() -> {
            MediaMetadataRetriever retriever = new MediaMetadataRetriever();
            Bitmap bitmap = null;
            try {
                if (videoUri != null) retriever.setDataSource(this, videoUri);
                else retriever.setDataSource(videoPath);
                bitmap = retriever.getFrameAtTime(positionUs,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                if (bitmap == null) throw new Exception("Frame unavailable for this file");
                File picturesRoot = getExternalFilesDir(Environment.DIRECTORY_PICTURES);
                if (picturesRoot == null) throw new Exception("App pictures storage is unavailable");
                File directory = new File(picturesRoot, "PWStudy");
                if (!directory.isDirectory() && !directory.mkdirs())
                    throw new Exception("Cannot create screenshot folder");
                File destination = new File(directory,
                        String.format(Locale.US, "frame_%d.png", System.currentTimeMillis()));
                try (FileOutputStream out = new FileOutputStream(destination)) {
                    if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
                        throw new Exception("Could not encode screenshot");
                }
                runOnUiThread(() -> toast("Saved in PWStudy app pictures"));
            } catch (Exception error) {
                runOnUiThread(() -> toast("Screenshot failed: " + error.getMessage()));
            } finally {
                if (bitmap != null) bitmap.recycle();
                try { retriever.release(); } catch (Exception ignored) {}
            }
        });
    }

    private void setLocked(boolean value) {
        locked = value;
        View scroll = (View) actionRow.getTag();
        scroll.setVisibility(locked ? View.GONE : View.VISIBLE);
        lockButton.setVisibility(locked ? View.VISIBLE : View.GONE);
        if (floatingRotate != null) floatingRotate.setVisibility(locked ? View.GONE : View.VISIBLE);
        playerView.setUseController(!locked);
    }

    private void enterFullscreen() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    @Override public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        enterFullscreen();
        if (playerRoot != null) playerRoot.post(this::restoreRotationShortcutPosition);
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) enterFullscreen();
    }

    @Override protected void onResume() {
        super.onResume();
        enterFullscreen();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        savePlaybackPosition();
        out.putLong(KEY_POSITION, resumePosition);
        out.putBoolean(KEY_PLAY, resumePlay);
        out.putFloat(KEY_SPEED, speed);
        out.putBoolean(KEY_MUTED, muted);
        out.putInt(KEY_REPEAT, repeatMode);
        out.putBoolean(KEY_NIGHT, night);
        out.putBoolean(KEY_LOCKED, locked);
        out.putLong(KEY_SLEEP_DEADLINE, sleepDeadlineElapsed);
        out.putBoolean(KEY_SUBTITLE_ENABLED, subtitleEnabled);
        out.putBoolean(KEY_SUBTITLE_EXPLICIT, subtitleSelectionExplicit);
        out.putBoolean(KEY_AUDIO_EXPLICIT, audioSelectionExplicit);
        out.putString(KEY_SUBTITLE_LANGUAGE, selectedSubtitleLanguage);
        out.putString(KEY_AUDIO_LANGUAGE, selectedAudioLanguage);
        out.putInt(KEY_ROTATION_OVERRIDE, rotationOverride);
        super.onSaveInstanceState(out);
    }

    @Override protected void onStop() {
        dismissBufferingDialog();
        handler.removeCallbacks(checkpointTask);
        savePlaybackPosition();
        releasePlayer();
        super.onStop();
    }

    private void savePlaybackPosition() {
        if (player != null) {
            if (historyPlayed) WatchHistory.record(this, mediaIdentity, player.getCurrentPosition(), player.getDuration(), player.getPlaybackState() == Player.STATE_ENDED);
            if (player.getPlaybackState() == Player.STATE_ENDED) {
                LectureProgressStore.clear(this, mediaIdentity);
                resumePosition = 0L;
                resumePlay = false;
                return;
            }
            resumePosition = Math.max(0L, player.getCurrentPosition());
            if (resumePosition > 0L) lastStablePlaybackPosition = resumePosition;
            else if (lastPlaybackError != null) resumePosition = lastStablePlaybackPosition;
            resumePlay = player.getPlayWhenReady();
            LectureProgressStore.save(this, mediaIdentity,
                    resumePosition, player.getDuration());
        }
    }

    private void dismissBufferingDialog() {
        if (bufferingDialog != null) {
            AlertDialog dialog = bufferingDialog;
            bufferingDialog = null;
            dialog.dismiss();
        }
    }

    private void releasePlayer() {
        dismissBufferingDialog();
        handler.removeCallbacks(bufferingWarning);
        bufferingSinceElapsed = 0L;
        manualRetryInProgress = false;
        if (player == null) return;
        if (playerView != null) playerView.setPlayer(null);
        player.release();
        player = null;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    @Override protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        releasePlayer();
        work.shutdown();
        super.onDestroy();
    }
}
