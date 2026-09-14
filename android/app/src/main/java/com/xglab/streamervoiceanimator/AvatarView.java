package com.xglab.streamervoiceanimator;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RectF;
import android.net.Uri;
import android.renderscript.Allocation;
import android.renderscript.Element;
import android.renderscript.RenderScript;
import android.renderscript.ScriptIntrinsicBlur;
import android.util.AttributeSet;
import android.view.View;

import java.io.IOException;
import java.io.InputStream;

public final class AvatarView extends View implements AvatarEngine.Listener,
        SharedPreferences.OnSharedPreferenceChangeListener {
    private static final float BASE_AVATAR_WIDTH_DP = 252f;
    private static final float OVERLAY_PADDING_DP = 38f;

    private final Paint imagePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint backgroundPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Bitmap[] avatarFrames = new Bitmap[4];
    private final boolean overlayMode;
    private AvatarFrame frame = new AvatarFrame(false, false, 0f, 0f, 0f);
    private Bitmap backgroundBitmap;
    private Bitmap displayedBackgroundBitmap;
    private String loadedBackgroundUri = "";
    private int loadedBlur = -1;
    private float renderScale = 1f;

    public AvatarView(Context context, boolean overlayMode) {
        super(context);
        this.overlayMode = overlayMode;
        initialize();
    }

    public AvatarView(Context context, AttributeSet attrs) {
        super(context, attrs);
        this.overlayMode = false;
        initialize();
    }

    private void initialize() {
        setLayerType(LAYER_TYPE_SOFTWARE, null);
        avatarFrames[0] = BitmapFactory.decodeResource(getResources(), R.drawable.eye_o_mouth_c);
        avatarFrames[1] = BitmapFactory.decodeResource(getResources(), R.drawable.eye_o_mouth_o);
        avatarFrames[2] = BitmapFactory.decodeResource(getResources(), R.drawable.eye_c_mouth_c);
        avatarFrames[3] = BitmapFactory.decodeResource(getResources(), R.drawable.eye_c_mouth_o);
        setContentDescription("XiGua 直播虚拟形象");
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        AppPreferences.get(getContext()).registerOnSharedPreferenceChangeListener(this);
        AvatarEngine.get().addListener(this);
        refreshBackgroundImage();
    }

    @Override
    protected void onDetachedFromWindow() {
        AvatarEngine.get().removeListener(this);
        AppPreferences.get(getContext()).unregisterOnSharedPreferenceChangeListener(this);
        super.onDetachedFromWindow();
    }

    @Override
    public void onAvatarFrame(AvatarFrame nextFrame) {
        frame = nextFrame;
        postInvalidateOnAnimation();
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences preferences, String key) {
        if (AppPreferences.KEY_BACKGROUND_IMAGE.equals(key)) refreshBackgroundImage();
        if (AppPreferences.KEY_BACKGROUND_BLUR.equals(key)) refreshBackgroundBlur();
        requestLayout();
        invalidate();
    }

    int getOverlayWidthPx() {
        return Math.max(1, Math.round(getAvatarWidthPx() + dp(OVERLAY_PADDING_DP * 2f)));
    }

    int getOverlayHeightPx() {
        float ratio = avatarFrames[0] == null ? 1.32f
                : (float) avatarFrames[0].getHeight() / (float) avatarFrames[0].getWidth();
        return Math.max(1, Math.round(getAvatarWidthPx() * ratio + dp(OVERLAY_PADDING_DP * 2f)));
    }

    void setRenderScale(float scale) {
        renderScale = Math.max(0.05f, scale);
        requestLayout();
        invalidate();
    }

    private float getAvatarWidthPx() {
        int percent = AppPreferences.avatarPercent(getContext());
        return dp(BASE_AVATAR_WIDTH_DP) * Math.max(0, percent) / 100f * renderScale;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!overlayMode) drawStageBackground(canvas);

        Bitmap avatar = chooseAvatarBitmap();
        if (avatar == null) return;

        float avatarWidth = getAvatarWidthPx();
        float avatarHeight = avatarWidth * avatar.getHeight() / (float) avatar.getWidth();
        float originX = (getWidth() - avatarWidth) / 2f;
        float originY = (getHeight() - avatarHeight) / 2f;

        float density = getResources().getDisplayMetrics().density;
        float x = originX + frame.shakeX * density * renderScale;
        float y = originY + frame.shakeY * density * renderScale;
        RectF destination = new RectF(x, y, x + avatarWidth, y + avatarHeight);

        // Overlay opacity is applied at WindowManager level so Android can correctly evaluate
        // obscuring opacity for safe touch-through. Foreground uses paint opacity directly.
        imagePaint.setAlpha(overlayMode ? 255
                : Math.round(255f * AppPreferences.avatarOpacity(getContext()) / 100f));
        canvas.save();
        if (AppPreferences.avatarMirrored(getContext())) {
            canvas.scale(-1f, 1f, destination.centerX(), destination.centerY());
        }
        SharedPreferences preferences = AppPreferences.get(getContext());
        if (preferences.getBoolean(AppPreferences.KEY_SHADOW, true)) {
            int shadowOpacity = preferences.getInt(
                    AppPreferences.KEY_SHADOW_OPACITY,
                    AppPreferences.DEFAULT_SHADOW_OPACITY
            );
            int shadowBlur = preferences.getInt(
                    AppPreferences.KEY_SHADOW_BLUR,
                    AppPreferences.DEFAULT_SHADOW_BLUR
            );
            if (shadowOpacity > 0) {
                shadowPaint.setAlpha(Math.max(0, Math.min(255,
                        Math.round(shadowOpacity * 2.55f))));
                shadowPaint.setColorFilter(new PorterDuffColorFilter(
                        Color.BLACK, PorterDuff.Mode.SRC_IN));
                float blurRadius = dp(Math.max(0.1f, shadowBlur * 0.24f)) * renderScale;
                shadowPaint.setMaskFilter(new BlurMaskFilter(blurRadius, BlurMaskFilter.Blur.NORMAL));
                float shadowOffset = dp(7f) * renderScale;
                RectF shadowDestination = new RectF(
                        destination.left,
                        destination.top + shadowOffset,
                        destination.right,
                        destination.bottom + shadowOffset
                );
                canvas.drawBitmap(avatar, null, shadowDestination, shadowPaint);
                shadowPaint.setMaskFilter(null);
                shadowPaint.setColorFilter(null);
                shadowPaint.setAlpha(255);
            }
        }
        canvas.drawBitmap(avatar, null, destination, imagePaint);
        canvas.restore();
        imagePaint.setAlpha(255);
    }

    private Bitmap chooseAvatarBitmap() {
        int index = 0;
        if (frame.eyesClosed) index += 2;
        if (frame.mouthOpen) index += 1;
        return avatarFrames[index];
    }

    private void drawStageBackground(Canvas canvas) {
        SharedPreferences preferences = AppPreferences.get(getContext());
        String mode = preferences.getString(AppPreferences.KEY_BACKGROUND_MODE, "color");
        Bitmap shownBackground = displayedBackgroundBitmap != null
                ? displayedBackgroundBitmap : backgroundBitmap;
        if ("image".equals(mode) && shownBackground != null) {
            float scale = Math.max(
                    getWidth() / (float) shownBackground.getWidth(),
                    getHeight() / (float) shownBackground.getHeight()
            );
            float width = shownBackground.getWidth() * scale;
            float height = shownBackground.getHeight() * scale;
            float left = (getWidth() - width) / 2f;
            float top = (getHeight() - height) / 2f;
            canvas.drawBitmap(shownBackground, null,
                    new RectF(left, top, left + width, top + height), backgroundPaint);
        } else {
            canvas.drawColor(preferences.getInt(
                    AppPreferences.KEY_BACKGROUND_COLOR,
                    AppPreferences.DEFAULT_BACKGROUND_COLOR
            ));
        }
    }

    void refreshBackgroundImage() {
        if (overlayMode) return;
        String uriText = AppPreferences.get(getContext()).getString(AppPreferences.KEY_BACKGROUND_IMAGE, "");
        if (uriText == null) uriText = "";
        if (uriText.equals(loadedBackgroundUri)) return;
        loadedBackgroundUri = uriText;
        backgroundBitmap = null;
        displayedBackgroundBitmap = null;
        loadedBlur = -1;
        if (uriText.isEmpty()) {
            invalidate();
            return;
        }
        try {
            Uri uri = Uri.parse(uriText);
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            try (InputStream input = getContext().getContentResolver().openInputStream(uri)) {
                BitmapFactory.decodeStream(input, null, options);
            }
            int maxSide = Math.max(options.outWidth, options.outHeight);
            options.inSampleSize = 1;
            while (maxSide / options.inSampleSize > 2048) options.inSampleSize *= 2;
            options.inJustDecodeBounds = false;
            try (InputStream input = getContext().getContentResolver().openInputStream(uri)) {
                backgroundBitmap = BitmapFactory.decodeStream(input, null, options);
            }
        } catch (IOException | SecurityException ignored) {
            backgroundBitmap = null;
        }
        refreshBackgroundBlur();
        invalidate();
    }

    private void refreshBackgroundBlur() {
        int blur = AppPreferences.get(getContext()).getInt(
                AppPreferences.KEY_BACKGROUND_BLUR,
                AppPreferences.DEFAULT_BACKGROUND_BLUR
        );
        if (blur == loadedBlur && displayedBackgroundBitmap != null) return;
        loadedBlur = blur;
        displayedBackgroundBitmap = backgroundBitmap;
        if (backgroundBitmap == null || blur <= 0) {
            invalidate();
            return;
        }
        Bitmap mutable = backgroundBitmap.copy(Bitmap.Config.ARGB_8888, true);
        if (mutable == null) return;
        RenderScript renderScript = null;
        Allocation input = null;
        Allocation output = null;
        ScriptIntrinsicBlur blurScript = null;
        try {
            renderScript = RenderScript.create(getContext().getApplicationContext());
            input = Allocation.createFromBitmap(renderScript, mutable);
            output = Allocation.createTyped(renderScript, input.getType());
            blurScript = ScriptIntrinsicBlur.create(renderScript, Element.U8_4(renderScript));
            blurScript.setRadius(Math.max(0.1f, Math.min(25f, blur * 0.25f)));
            blurScript.setInput(input);
            blurScript.forEach(output);
            output.copyTo(mutable);
            displayedBackgroundBitmap = mutable;
        } catch (RuntimeException ignored) {
            displayedBackgroundBitmap = backgroundBitmap;
        } finally {
            if (blurScript != null) blurScript.destroy();
            if (input != null) input.destroy();
            if (output != null) output.destroy();
            if (renderScript != null) renderScript.destroy();
        }
        invalidate();
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }
}
