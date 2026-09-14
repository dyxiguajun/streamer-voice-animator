package com.xglab.streamervoiceanimator;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.PathInterpolator;

final class BubbleView extends View implements CaptionEngine.Listener,
        SharedPreferences.OnSharedPreferenceChangeListener {
    private static final float PREVIEW_SCALE = 0.34f;
    interface LayoutUpdateListener {
        void onBubbleLayoutChanged(BubbleView view);
    }

    interface DragListener {
        void onBubbleDrag(float deltaXDp, float deltaYDp, boolean finished);
    }

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint anchorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final boolean previewMode;
    private CaptionFrame caption = new CaptionFrame("", false, false, "", 0);
    private StaticLayout textLayout;
    private int targetWidth;
    private int targetHeight;
    private int animatedWidth;
    private int animatedHeight;
    private float textReveal = 1f;
    private boolean anchorVisible;
    private ValueAnimator sizeAnimator;
    private ValueAnimator textAnimator;
    private LayoutUpdateListener layoutUpdateListener;
    private DragListener dragListener;
    private float downRawX;
    private float downRawY;
    private float lastRawX;
    private float lastRawY;

    private final Runnable hideAnchor = () -> {
        anchorVisible = false;
        invalidate();
    };

    BubbleView(Context context, boolean previewMode) {
        super(context);
        this.previewMode = previewMode;
        initialize();
    }

    public BubbleView(Context context, AttributeSet attrs) {
        super(context, attrs);
        this.previewMode = false;
        initialize();
    }

    private void initialize() {
        setLayerType(LAYER_TYPE_SOFTWARE, null);
        setFocusable(false);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        anchorPaint.setStyle(Paint.Style.STROKE);
        anchorPaint.setStrokeWidth(dp(2f));
        anchorPaint.setColor(0xFF087F76);
        caption = previewMode
                ? new CaptionFrame("设置预览…", true, true, "", 0)
                : CaptionEngine.get().currentFrame();
        recalculate(false, false);
    }

    void setLayoutUpdateListener(LayoutUpdateListener listener) {
        layoutUpdateListener = listener;
    }

    void setDragListener(DragListener listener) {
        dragListener = listener;
    }

    int getAnimatedWidthPx() {
        return Math.max(1, animatedWidth);
    }

    int getAnimatedHeightPx() {
        return Math.max(1, animatedHeight);
    }

    boolean isPositionLocked() {
        return AppPreferences.overlayPositionLocked(getContext())
                || AppPreferences.get(getContext())
                .getBoolean(AppPreferences.KEY_BUBBLE_POSITION_LOCKED, false);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        AppPreferences.get(getContext()).registerOnSharedPreferenceChangeListener(this);
        if (!previewMode) CaptionEngine.get().addListener(this);
        recalculate(false, false);
    }

    @Override
    protected void onDetachedFromWindow() {
        if (!previewMode) CaptionEngine.get().removeListener(this);
        AppPreferences.get(getContext()).unregisterOnSharedPreferenceChangeListener(this);
        handler.removeCallbacks(hideAnchor);
        if (sizeAnimator != null) sizeAnimator.cancel();
        if (textAnimator != null) textAnimator.cancel();
        super.onDetachedFromWindow();
    }

    @Override
    public void onCaptionFrame(CaptionFrame frame) {
        boolean textChanged = !caption.text.equals(frame.text);
        caption = frame;
        recalculate(textChanged, textChanged);
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences sharedPreferences, String key) {
        recalculate(false, false);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(
                resolveSize(Math.max(1, animatedWidth), widthMeasureSpec),
                resolveSize(Math.max(1, animatedHeight), heightMeasureSpec)
        );
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!shouldShow()) return;
        SharedPreferences preferences = AppPreferences.get(getContext());
        float scale = preferences.getInt(
                AppPreferences.KEY_BUBBLE_SCALE,
                AppPreferences.DEFAULT_BUBBLE_SCALE
        ) / 100f * (previewMode ? PREVIEW_SCALE : 1f);
        float outerMargin = dp(22f) * scale;
        float tailHeight = usesTail() ? dp(27f) * scale : 0f;
        RectF body = new RectF(
                outerMargin,
                outerMargin,
                getWidth() - outerMargin,
                getHeight() - tailHeight - outerMargin
        );
        String shape = preferences.getString(
                AppPreferences.KEY_BUBBLE_SHAPE,
                AppPreferences.DEFAULT_BUBBLE_SHAPE
        );
        Path shapePath = createShapePath(shape, body, scale);

        int fillColor = preferences.getInt(
                AppPreferences.KEY_BUBBLE_BACKGROUND_COLOR,
                AppPreferences.DEFAULT_BUBBLE_BACKGROUND_COLOR
        );
        int fillOpacity = preferences.getInt(
                AppPreferences.KEY_BUBBLE_BACKGROUND_OPACITY,
                AppPreferences.DEFAULT_BUBBLE_BACKGROUND_OPACITY
        );
        int strokeColor = preferences.getInt(
                AppPreferences.KEY_BUBBLE_STROKE_COLOR,
                AppPreferences.DEFAULT_BUBBLE_STROKE_COLOR
        );
        int strokeOpacity = preferences.getInt(
                AppPreferences.KEY_BUBBLE_STROKE_OPACITY,
                AppPreferences.DEFAULT_BUBBLE_STROKE_OPACITY
        );
        fillPaint.setColor(withOpacity(fillColor, fillOpacity));
        fillPaint.setStyle(Paint.Style.FILL);
        fillPaint.setShadowLayer(dp(12f) * scale, 0f, dp(6f) * scale, 0x48000000);
        strokePaint.setColor(withOpacity(strokeColor, strokeOpacity));
        strokePaint.setStrokeWidth(dp(3f) * scale);

        boolean mirrored = preferences.getBoolean(AppPreferences.KEY_BUBBLE_MIRRORED, false);
        canvas.save();
        if (mirrored) canvas.scale(-1f, 1f, getWidth() / 2f, getHeight() / 2f);
        canvas.drawPath(shapePath, fillPaint);
        fillPaint.clearShadowLayer();
        canvas.drawPath(shapePath, strokePaint);
        canvas.restore();

        drawCaptionText(canvas, body, scale, preferences, shape);
        if (anchorVisible && !isPositionLocked() && !previewMode) {
            drawAnchor(canvas, mirrored, body, tailHeight, scale);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (previewMode || isPositionLocked() || dragListener == null) return false;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downRawX = lastRawX = event.getRawX();
                downRawY = lastRawY = event.getRawY();
                showAnchor();
                return true;
            case MotionEvent.ACTION_MOVE:
                float deltaX = event.getRawX() - lastRawX;
                float deltaY = event.getRawY() - lastRawY;
                lastRawX = event.getRawX();
                lastRawY = event.getRawY();
                dragListener.onBubbleDrag(deltaX / density(), deltaY / density(), false);
                showAnchor();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragListener.onBubbleDrag(0f, 0f, true);
                showAnchor();
                return true;
            default:
                return true;
        }
    }

    private void recalculate(boolean animateSize, boolean animateText) {
        SharedPreferences preferences = AppPreferences.get(getContext());
        textPaint.setColor(preferences.getInt(
                AppPreferences.KEY_BUBBLE_TEXT_COLOR,
                AppPreferences.DEFAULT_BUBBLE_TEXT_COLOR
        ));
        float scale = preferences.getInt(
                AppPreferences.KEY_BUBBLE_SCALE,
                AppPreferences.DEFAULT_BUBBLE_SCALE
        ) / 100f * (previewMode ? PREVIEW_SCALE : 1f);
        int fontSize = preferences.getInt(
                AppPreferences.KEY_BUBBLE_FONT_SIZE,
                AppPreferences.DEFAULT_BUBBLE_FONT_SIZE
        );
        String family = preferences.getString(
                AppPreferences.KEY_BUBBLE_FONT_FAMILY,
                AppPreferences.DEFAULT_BUBBLE_FONT_FAMILY
        );
        textPaint.setTextSize(sp(fontSize) * scale);
        textPaint.setTypeface(Typeface.create(family, Typeface.NORMAL));

        String shownText = previewMode ? "设置预览…" : caption.text;
        String shape = preferences.getString(
                AppPreferences.KEY_BUBBLE_SHAPE,
                AppPreferences.DEFAULT_BUBBLE_SHAPE
        );
        int maxTextWidth = Math.round(dp(310f) * scale);
        int desiredTextWidth = Math.min(maxTextWidth,
                Math.max(Math.round(dp(80f) * scale),
                        Math.round(textPaint.measureText(shownText) + dp(8f) * scale)));
        textLayout = StaticLayout.Builder.obtain(
                        shownText,
                        0,
                        shownText.length(),
                        textPaint,
                        Math.max(1, desiredTextWidth)
                )
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setIncludePad(true)
                .setLineSpacing(0f, 1.08f)
                .setMaxLines(5)
                .setEllipsize(android.text.TextUtils.TruncateAt.END)
                .build();

        float horizontalPadding = dp(horizontalPaddingForShape(shape)) * scale;
        float verticalPadding = dp(22f) * scale;
        float outerMargin = dp(22f) * scale;
        int bodyWidth = Math.round(Math.max(
                dp(130f) * scale,
                textLayout.getWidth() + horizontalPadding * 2f
        ));
        int bodyHeight = Math.round(Math.max(
                dp(76f) * scale,
                textLayout.getHeight() + verticalPadding * 2f + dp(4f) * scale
        ));
        int maxHeight = Math.round(dp(190f) * scale);
        int newHeight = Math.min(maxHeight, bodyHeight)
                + (usesTail() ? Math.round(dp(27f) * scale) : 0)
                + Math.round(outerMargin * 2f);
        targetWidth = Math.max(1, bodyWidth + Math.round(outerMargin * 2f));
        targetHeight = Math.max(1, newHeight);

        // Text always receives its final layout immediately. Growing the window is also
        // immediate to prevent glyphs being clipped or reflowing during the surface animation.
        boolean canAnimateWithoutClipping = animateSize
                && targetWidth <= animatedWidth && targetHeight <= animatedHeight;
        if (animatedWidth <= 1 || !canAnimateWithoutClipping) {
            animatedWidth = targetWidth;
            animatedHeight = targetHeight;
            notifyLayoutChanged();
        } else {
            animateToTarget();
        }
        if (animateText) animateTextReveal();
        else textReveal = 1f;
        setVisibility(shouldShow() ? VISIBLE : INVISIBLE);
        invalidate();
    }

    private void animateToTarget() {
        if (sizeAnimator != null) sizeAnimator.cancel();
        int startWidth = animatedWidth;
        int startHeight = animatedHeight;
        int duration = AppPreferences.get(getContext()).getInt(
                AppPreferences.KEY_BUBBLE_ANIMATION_MS,
                AppPreferences.DEFAULT_BUBBLE_ANIMATION_MS
        );
        sizeAnimator = ValueAnimator.ofFloat(0f, 1f);
        sizeAnimator.setDuration(Math.max(50, Math.min(1500, duration)));
        sizeAnimator.setInterpolator(new PathInterpolator(0.16f, 1f, 0.3f, 1f));
        sizeAnimator.addUpdateListener(animation -> {
            float progress = (float) animation.getAnimatedValue();
            animatedWidth = Math.round(startWidth + (targetWidth - startWidth) * progress);
            animatedHeight = Math.round(startHeight + (targetHeight - startHeight) * progress);
            notifyLayoutChanged();
            invalidate();
        });
        sizeAnimator.start();
    }

    private void animateTextReveal() {
        if (textAnimator != null) textAnimator.cancel();
        int configuredDuration = AppPreferences.get(getContext()).getInt(
                AppPreferences.KEY_BUBBLE_ANIMATION_MS,
                AppPreferences.DEFAULT_BUBBLE_ANIMATION_MS
        );
        // Partial ASR results can arrive several times a second. Keep the previous
        // line substantially visible so corrections feel like a soft update instead
        // of flashing off, while the text layout itself snaps to its final bounds.
        textReveal = 0.76f;
        textAnimator = ValueAnimator.ofFloat(0f, 1f);
        textAnimator.setDuration(Math.max(70, Math.min(180,
                Math.round(configuredDuration * 0.25f))));
        textAnimator.setInterpolator(new PathInterpolator(0.16f, 1f, 0.3f, 1f));
        textAnimator.addUpdateListener(animation -> {
            float progress = (float) animation.getAnimatedValue();
            textReveal = 0.76f + progress * 0.24f;
            invalidate();
        });
        textAnimator.start();
    }

    private void notifyLayoutChanged() {
        requestLayout();
        if (layoutUpdateListener != null) post(() -> layoutUpdateListener.onBubbleLayoutChanged(this));
    }

    private void drawCaptionText(Canvas canvas, RectF body, float scale,
                                 SharedPreferences preferences, String shape) {
        if (textLayout == null) return;
        float left = (getWidth() - textLayout.getWidth()) / 2f;
        float top = body.top + (body.height() - textLayout.getHeight()) / 2f;
        int textColor = preferences.getInt(
                AppPreferences.KEY_BUBBLE_TEXT_COLOR,
                AppPreferences.DEFAULT_BUBBLE_TEXT_COLOR
        );
        textPaint.setColor(Color.argb(
                Math.round(255f * textReveal),
                Color.red(textColor),
                Color.green(textColor),
                Color.blue(textColor)
        ));
        canvas.save();
        canvas.translate(left, top + (1f - textReveal) * dp(5f) * scale);
        textLayout.draw(canvas);
        canvas.restore();
    }

    private Path createShapePath(String shape, RectF body, float scale) {
        Path path = new Path();
        if ("rectangle".equals(shape)) {
            path.addRect(body, Path.Direction.CW);
        } else if ("ellipse".equals(shape)) {
            path.addOval(body, Path.Direction.CW);
        } else if ("rounded".equals(shape)) {
            path.addRoundRect(body, dp(22f) * scale, dp(22f) * scale, Path.Direction.CW);
        } else if ("explosion".equals(shape)) {
            createExplosionPath(path, body);
        } else if ("american".equals(shape)) {
            path.addRoundRect(body, body.height() * 0.28f, body.height() * 0.28f, Path.Direction.CW);
        } else if ("thought".equals(shape)) {
            path.addRoundRect(body, body.height() * 0.46f, body.height() * 0.46f, Path.Direction.CW);
            float side = dp(18f) * scale;
            path.addCircle(body.right - side, body.bottom + side * 0.55f, side * 0.55f, Path.Direction.CW);
            path.addCircle(body.right - side * 0.25f, body.bottom + side * 1.25f, side * 0.28f, Path.Direction.CW);
        } else {
            path.addRoundRect(body, body.height() * 0.44f, body.height() * 0.44f, Path.Direction.CW);
            Path tail = new Path();
            float tailStart = body.right - body.width() * 0.34f;
            float tailEnd = body.right - body.width() * 0.16f;
            tail.moveTo(tailStart, body.bottom - dp(4f) * scale);
            tail.lineTo(body.right - dp(9f) * scale, body.bottom + dp(25f) * scale);
            tail.lineTo(tailEnd, body.bottom - dp(4f) * scale);
            tail.close();
            path.op(tail, Path.Op.UNION);
        }
        return path;
    }

    private void createExplosionPath(Path path, RectF body) {
        int points = 18;
        float centerX = body.centerX();
        float centerY = body.centerY();
        float outerX = body.width() / 2f;
        float outerY = body.height() / 2f;
        for (int index = 0; index < points * 2; index++) {
            double angle = -Math.PI / 2d + Math.PI * index / points;
            float radius = index % 2 == 0 ? 1f : 0.78f;
            float x = centerX + (float) Math.cos(angle) * outerX * radius;
            float y = centerY + (float) Math.sin(angle) * outerY * radius;
            if (index == 0) path.moveTo(x, y); else path.lineTo(x, y);
        }
        path.close();
    }

    private void drawAnchor(Canvas canvas, boolean mirrored, RectF body, float tailHeight, float scale) {
        float x = mirrored ? body.left + dp(6f) * scale : body.right - dp(6f) * scale;
        float y = Math.min(getHeight() - dp(8f), body.bottom + Math.max(tailHeight, dp(10f)));
        float arm = dp(12f) * scale;
        canvas.drawLine(x - arm, y, x + arm, y, anchorPaint);
        canvas.drawLine(x, y - arm, x, y + arm, anchorPaint);
        canvas.drawCircle(x, y, dp(5f) * scale, anchorPaint);
    }

    private boolean usesTail() {
        String shape = AppPreferences.get(getContext()).getString(
                AppPreferences.KEY_BUBBLE_SHAPE,
                AppPreferences.DEFAULT_BUBBLE_SHAPE
        );
        return "dialogue".equals(shape) || "thought".equals(shape);
    }

    private float horizontalPaddingForShape(String shape) {
        if ("explosion".equals(shape)) return 44f;
        if ("ellipse".equals(shape)) return 34f;
        if ("american".equals(shape)) return 32f;
        return 28f;
    }

    private boolean shouldShow() {
        return previewMode || (AppPreferences.bubbleEnabled(getContext()) && !caption.text.isEmpty());
    }

    private void showAnchor() {
        anchorVisible = true;
        handler.removeCallbacks(hideAnchor);
        handler.postDelayed(hideAnchor, 5000L);
        invalidate();
    }

    private int withOpacity(int color, int opacityPercent) {
        return Color.argb(
                Math.max(0, Math.min(255, Math.round(opacityPercent * 2.55f))),
                Color.red(color),
                Color.green(color),
                Color.blue(color)
        );
    }

    private float density() {
        return getResources().getDisplayMetrics().density;
    }

    private float dp(float value) {
        return value * density();
    }

    private float sp(float value) {
        return value * getResources().getDisplayMetrics().scaledDensity;
    }
}
