package com.xglab.streamervoiceanimator;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.WindowManager;

public final class OverlayService extends Service implements
        SharedPreferences.OnSharedPreferenceChangeListener, CaptionEngine.Listener {
    static final String ACTION_START = "com.xglab.streamervoiceanimator.START";
    static final String ACTION_SHOW = "com.xglab.streamervoiceanimator.SHOW";
    static final String ACTION_HIDE = "com.xglab.streamervoiceanimator.HIDE";
    static final String ACTION_STOP = "com.xglab.streamervoiceanimator.STOP";

    private static final String CHANNEL_ID = "avatar_overlay";
    private static final int NOTIFICATION_ID = 3001;

    private WindowManager windowManager;
    private AvatarView overlayView;
    private WindowManager.LayoutParams overlayParams;
    private BubbleView bubbleView;
    private WindowManager.LayoutParams bubbleParams;
    private boolean overlayRequested;

    static void send(Context context, String action) {
        Intent intent = new Intent(context, OverlayService.class).setAction(action);
        if (ACTION_START.equals(action)) context.startForegroundService(intent);
        else context.startService(intent);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        AppPreferences.get(this).registerOnSharedPreferenceChangeListener(this);
        createNotificationChannel();
        startAsForeground();
        AvatarEngine.get().start(this);
        CaptionEngine.get().start(this);
        CaptionEngine.get().addListener(this);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_START : intent.getAction();
        if (ACTION_START.equals(action)) {
            startAsForeground();
            AvatarEngine.get().start(this);
        } else if (ACTION_SHOW.equals(action)) {
            overlayRequested = true;
            showOverlayIfPermitted();
        } else if (ACTION_HIDE.equals(action)) {
            overlayRequested = false;
            removeOverlay();
        } else if (ACTION_STOP.equals(action)) {
            overlayRequested = false;
            removeOverlay();
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
        }
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        removeOverlay();
        CaptionEngine.get().removeListener(this);
        AppPreferences.get(this).unregisterOnSharedPreferenceChangeListener(this);
        super.onDestroy();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (overlayView != null) updateOverlaySizeAndPosition(true);
        if (bubbleView != null) updateBubbleLayout();
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences preferences, String key) {
        if (overlayView == null && bubbleView == null) return;
        if (AppPreferences.KEY_AVATAR_PERCENT.equals(key)
                || AppPreferences.KEY_OVERLAY_X.equals(key)
                || AppPreferences.KEY_OVERLAY_Y.equals(key)) {
            updateOverlaySizeAndPosition(false);
            updateBubbleLayout();
        } else if (AppPreferences.KEY_OVERLAY_POSITION_LOCKED.equals(key)
                || AppPreferences.KEY_AVATAR_OPACITY.equals(key)) {
            updateOverlayInteractionMode();
            if (AppPreferences.KEY_OVERLAY_POSITION_LOCKED.equals(key)) updateBubbleLayout();
        } else if (key == null || key.startsWith("bubble_") || AppPreferences.KEY_BUBBLE_ENABLED.equals(key)) {
            updateBubbleOverlay();
        } else {
            if (overlayView != null) overlayView.invalidate();
            if (bubbleView != null) bubbleView.invalidate();
        }
    }

    @Override
    public void onCaptionFrame(CaptionFrame frame) {
        if (overlayRequested) updateBubbleOverlay();
    }

    private void startAsForeground() {
        Intent openIntent = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent openPending = PendingIntent.getActivity(
                this,
                1,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        Intent stopIntent = new Intent(this, OverlayService.class).setAction(ACTION_STOP);
        PendingIntent stopPending = PendingIntent.getService(
                this,
                2,
                stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        Notification notification = new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("Streamer Voice Animator")
                .setContentText("正在用音量驱动角色")
                .setContentIntent(openPending)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(
                        android.R.drawable.ic_menu_close_clear_cancel,
                        "关闭悬浮窗",
                        stopPending
                ).build())
                .build();

        if (Build.VERSION.SDK_INT >= 29) {
            int serviceTypes = 0;
            if (Build.VERSION.SDK_INT >= 34) serviceTypes |= ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE;
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                serviceTypes |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
            }
            if (serviceTypes != 0) startForeground(NOTIFICATION_ID, notification, serviceTypes);
            else startForeground(NOTIFICATION_ID, notification);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    private void createNotificationChannel() {
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                "虚拟形象悬浮窗",
                NotificationManager.IMPORTANCE_LOW
        );
        channel.setDescription("后台麦克风检测和虚拟形象悬浮窗");
        getSystemService(NotificationManager.class).createNotificationChannel(channel);
    }

    private void showOverlayIfPermitted() {
        if (!overlayRequested || overlayView != null || !Settings.canDrawOverlays(this)) return;
        overlayView = new AvatarView(this, true);
        overlayParams = new WindowManager.LayoutParams(
                overlayView.getOverlayWidthPx(),
                overlayView.getOverlayHeightPx(),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                overlayFlags(),
                PixelFormat.TRANSLUCENT
        );
        overlayParams.gravity = Gravity.TOP | Gravity.START;
        restoreOrCenterPosition();
        applyOverlayOpacity();
        overlayView.setOnTouchListener(new DragOnlyTouchListener());
        windowManager.addView(overlayView, overlayParams);
        updateBubbleOverlay();
    }

    private int overlayFlags() {
        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
        if (AppPreferences.overlayPositionLocked(this)) {
            flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        }
        return flags;
    }

    private void updateOverlayInteractionMode() {
        if (overlayView == null || overlayParams == null) return;
        overlayParams.flags = overlayFlags();
        applyOverlayOpacity();
        try {
            windowManager.updateViewLayout(overlayView, overlayParams);
        } catch (IllegalArgumentException ignored) {
            // The overlay may be removed while a setting is being applied.
        }
    }

    private void applyOverlayOpacity() {
        if (overlayParams == null) return;
        float requested = AppPreferences.avatarOpacity(this) / 100f;
        // Android 12+ blocks untrusted touches through a TYPE_APPLICATION_OVERLAY window
        // whose obscuring opacity is greater than 0.8. Leave a small tolerance margin.
        overlayParams.alpha = AppPreferences.overlayPositionLocked(this)
                ? Math.min(requested, 0.79f)
                : requested;
    }

    private void restoreOrCenterPosition() {
        SharedPreferences preferences = AppPreferences.get(this);
        int storedX = preferences.getInt(AppPreferences.KEY_OVERLAY_X, AppPreferences.UNSET_POSITION);
        int storedY = preferences.getInt(AppPreferences.KEY_OVERLAY_Y, AppPreferences.UNSET_POSITION);
        android.util.DisplayMetrics metrics = getResources().getDisplayMetrics();
        overlayParams.x = storedX == AppPreferences.UNSET_POSITION
                ? Math.max(0, metrics.widthPixels - overlayParams.width - dp(16))
                : storedX;
        overlayParams.y = storedY == AppPreferences.UNSET_POSITION
                ? Math.max(0, (metrics.heightPixels - overlayParams.height) / 2)
                : storedY;
        clampPosition();
    }

    private void updateOverlaySizeAndPosition(boolean clampAfterRotation) {
        if (overlayView == null || overlayParams == null) return;
        overlayParams.width = overlayView.getOverlayWidthPx();
        overlayParams.height = overlayView.getOverlayHeightPx();
        SharedPreferences preferences = AppPreferences.get(this);
        if (!clampAfterRotation) {
            overlayParams.x = preferences.getInt(AppPreferences.KEY_OVERLAY_X, overlayParams.x);
            overlayParams.y = preferences.getInt(AppPreferences.KEY_OVERLAY_Y, overlayParams.y);
        }
        clampPosition();
        try {
            windowManager.updateViewLayout(overlayView, overlayParams);
        } catch (IllegalArgumentException ignored) {
            // The view can be detached between a preference callback and this update.
        }
        updateBubbleLayout();
    }

    private void clampPosition() {
        android.util.DisplayMetrics metrics = getResources().getDisplayMetrics();
        int maxX = Math.max(0, metrics.widthPixels - overlayParams.width);
        int maxY = Math.max(0, metrics.heightPixels - overlayParams.height);
        overlayParams.x = Math.max(0, Math.min(maxX, overlayParams.x));
        overlayParams.y = Math.max(0, Math.min(maxY, overlayParams.y));
    }

    private void removeOverlay() {
        removeBubbleOverlay();
        if (overlayView == null) return;
        try {
            windowManager.removeView(overlayView);
        } catch (IllegalArgumentException ignored) {
            // Already removed by the system.
        }
        overlayView = null;
        overlayParams = null;
    }

    private void updateBubbleOverlay() {
        if (!overlayRequested || overlayParams == null || !Settings.canDrawOverlays(this)
                || !AppPreferences.bubbleEnabled(this)
                || CaptionEngine.get().currentFrame().text.isEmpty()) {
            removeBubbleOverlay();
            return;
        }
        if (bubbleView == null) {
            bubbleView = new BubbleView(this, false);
            bubbleView.setLayoutUpdateListener(view -> updateBubbleLayout());
            bubbleView.setDragListener((deltaXDp, deltaYDp, finished) -> {
                SharedPreferences preferences = AppPreferences.get(this);
                float nextX = preferences.getFloat(
                        AppPreferences.KEY_BUBBLE_POSITION_X,
                        AppPreferences.DEFAULT_BUBBLE_POSITION_X
                ) + deltaXDp;
                float nextY = preferences.getFloat(
                        AppPreferences.KEY_BUBBLE_POSITION_Y,
                        AppPreferences.DEFAULT_BUBBLE_POSITION_Y
                ) + deltaYDp;
                preferences.edit()
                        .putFloat(AppPreferences.KEY_BUBBLE_POSITION_X, nextX)
                        .putFloat(AppPreferences.KEY_BUBBLE_POSITION_Y, nextY)
                        .apply();
            });
            bubbleParams = new WindowManager.LayoutParams(
                    bubbleView.getAnimatedWidthPx(),
                    bubbleView.getAnimatedHeightPx(),
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    bubbleFlags(),
                    PixelFormat.TRANSLUCENT
            );
            bubbleParams.gravity = Gravity.TOP | Gravity.START;
            positionBubble();
            windowManager.addView(bubbleView, bubbleParams);
        } else {
            updateBubbleLayout();
        }
    }

    private void updateBubbleLayout() {
        if (bubbleView == null || bubbleParams == null || overlayParams == null) return;
        bubbleParams.width = bubbleView.getAnimatedWidthPx();
        bubbleParams.height = bubbleView.getAnimatedHeightPx();
        bubbleParams.flags = bubbleFlags();
        positionBubble();
        try {
            windowManager.updateViewLayout(bubbleView, bubbleParams);
        } catch (IllegalArgumentException ignored) {
            // The caption can finish while an animated size update is queued.
        }
    }

    private int bubbleFlags() {
        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
        if (AppPreferences.get(this).getBoolean(
                AppPreferences.KEY_BUBBLE_POSITION_LOCKED,
                false
        ) || AppPreferences.overlayPositionLocked(this)) {
            flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        }
        return flags;
    }

    private void positionBubble() {
        if (bubbleParams == null || overlayParams == null) return;
        SharedPreferences preferences = AppPreferences.get(this);
        float offsetX = preferences.getFloat(
                AppPreferences.KEY_BUBBLE_POSITION_X,
                AppPreferences.DEFAULT_BUBBLE_POSITION_X
        ) * getResources().getDisplayMetrics().density;
        float offsetY = preferences.getFloat(
                AppPreferences.KEY_BUBBLE_POSITION_Y,
                AppPreferences.DEFAULT_BUBBLE_POSITION_Y
        ) * getResources().getDisplayMetrics().density;
        float avatarCenterX = overlayParams.x + overlayParams.width / 2f;
        float avatarCenterY = overlayParams.y + overlayParams.height / 2f;
        bubbleParams.x = Math.round(avatarCenterX + offsetX - bubbleParams.width / 2f);
        bubbleParams.y = Math.round(avatarCenterY + offsetY - bubbleParams.height / 2f);
        android.util.DisplayMetrics metrics = getResources().getDisplayMetrics();
        bubbleParams.x = Math.max(0, Math.min(
                Math.max(0, metrics.widthPixels - bubbleParams.width),
                bubbleParams.x
        ));
        bubbleParams.y = Math.max(0, Math.min(
                Math.max(0, metrics.heightPixels - bubbleParams.height),
                bubbleParams.y
        ));
    }

    private void removeBubbleOverlay() {
        if (bubbleView == null) return;
        try {
            windowManager.removeView(bubbleView);
        } catch (IllegalArgumentException ignored) {
            // Already removed by the system.
        }
        bubbleView = null;
        bubbleParams = null;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private final class DragOnlyTouchListener implements android.view.View.OnTouchListener {
        private float downRawX;
        private float downRawY;
        private int downWindowX;
        private int downWindowY;

        @Override
        public boolean onTouch(android.view.View view, MotionEvent event) {
            if (overlayParams == null) return true;
            if (AppPreferences.overlayPositionLocked(OverlayService.this)) return false;
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downRawX = event.getRawX();
                    downRawY = event.getRawY();
                    downWindowX = overlayParams.x;
                    downWindowY = overlayParams.y;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    overlayParams.x = downWindowX + Math.round(event.getRawX() - downRawX);
                    overlayParams.y = downWindowY + Math.round(event.getRawY() - downRawY);
                    clampPosition();
                    windowManager.updateViewLayout(overlayView, overlayParams);
                    updateBubbleLayout();
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    AppPreferences.get(OverlayService.this).edit()
                            .putInt(AppPreferences.KEY_OVERLAY_X, overlayParams.x)
                            .putInt(AppPreferences.KEY_OVERLAY_Y, overlayParams.y)
                            .apply();
                    return true;
                default:
                    return true;
            }
        }
    }
}
