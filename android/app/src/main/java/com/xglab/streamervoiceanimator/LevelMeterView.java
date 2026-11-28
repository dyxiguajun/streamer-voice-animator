package com.xglab.streamervoiceanimator;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

final class LevelMeterView extends View implements SharedPreferences.OnSharedPreferenceChangeListener {
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint markerOutlinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint markerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float level;
    private int activeColor;

    LevelMeterView(Context context) {
        super(context);
        markerOutlinePaint.setStrokeWidth(dp(4f));
        markerPaint.setStrokeWidth(dp(2f));
        setContentDescription("实时输入音量与讲话阈值刻度");
    }

    void setPalette(UiTheme.Palette colors) {
        trackPaint.setColor(colors.outline());
        markerOutlinePaint.setColor(colors.surface());
        markerPaint.setColor(colors.text());
        activeColor = colors.primary();
        updateGradient(getWidth());
        invalidate();
    }

    void setLevel(float value) {
        level = Math.max(0f, Math.min(100f, value));
        invalidate();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        AppPreferences.get(getContext()).registerOnSharedPreferenceChangeListener(this);
    }

    @Override protected void onDetachedFromWindow() {
        AppPreferences.get(getContext()).unregisterOnSharedPreferenceChangeListener(this);
        super.onDetachedFromWindow();
    }

    @Override public void onSharedPreferenceChanged(SharedPreferences preferences, String key) {
        if (key == null || AppPreferences.KEY_THRESHOLD.equals(key)) invalidate();
    }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        updateGradient(width);
    }

    private void updateGradient(int width) {
        if (width <= 0) return;
        fillPaint.setShader(new LinearGradient(0f, 0f, width, 0f,
                new int[]{activeColor, activeColor, 0xFFEEB444, 0xFFDC6262},
                new float[]{0f, 0.68f, 0.88f, 1f}, Shader.TileMode.CLAMP));
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float centerY = getHeight() / 2f;
        float halfTrack = dp(4f);
        RectF track = new RectF(0f, centerY - halfTrack, getWidth(), centerY + halfTrack);
        canvas.drawRoundRect(track, halfTrack, halfTrack, trackPaint);
        float fillWidth = getWidth() * level / 100f;
        if (fillWidth > 0f) {
            canvas.save();
            canvas.clipRect(0f, track.top, fillWidth, track.bottom);
            canvas.drawRoundRect(track, halfTrack, halfTrack, fillPaint);
            canvas.restore();
        }
        float markerX = getWidth() * AppPreferences.threshold(getContext()) / 100f;
        canvas.drawLine(markerX, centerY - dp(7f), markerX, centerY + dp(7f), markerOutlinePaint);
        canvas.drawLine(markerX, centerY - dp(7f), markerX, centerY + dp(7f), markerPaint);
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }
}
