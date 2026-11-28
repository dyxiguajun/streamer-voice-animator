package com.xglab.streamervoiceanimator;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;

final class AppPreferences {
    static final String FILE = "streamer_voice_animator";

    static final String KEY_UI_THEME = "ui_theme";
    static final String KEY_THRESHOLD = "threshold";
    static final String KEY_MICROPHONE_ENABLED = "microphone_enabled";
    static final String KEY_INPUT_GAIN_DB = "input_gain_db";
    static final String KEY_SAMPLING_HOLD_MS = "sampling_hold_ms";
    static final String KEY_AVATAR_PERCENT = "avatar_percent";
    static final String KEY_AVATAR_OPACITY = "avatar_opacity";
    static final String KEY_AVATAR_MIRRORED = "avatar_mirrored";
    static final String KEY_OVERLAY_POSITION_LOCKED = "overlay_position_locked";
    static final String KEY_BACKGROUND_MODE = "background_mode";
    static final String KEY_BACKGROUND_COLOR = "background_color";
    static final String KEY_BACKGROUND_IMAGE = "background_image";
    static final String KEY_BACKGROUND_BLUR = "background_blur";
    static final String KEY_SHADOW = "shadow";
    static final String KEY_SHADOW_OPACITY = "shadow_opacity";
    static final String KEY_SHADOW_BLUR = "shadow_blur";
    static final String KEY_SHAKE_X = "shake_x";
    static final String KEY_SHAKE_Y = "shake_y";
    static final String KEY_SHAKE_FREQUENCY = "shake_frequency";
    static final String KEY_SHAKE_EASING = "shake_easing";
    static final String KEY_BLINK_INTERVAL_MIN = "blink_interval_min";
    static final String KEY_BLINK_INTERVAL_MAX = "blink_interval_max";
    static final String KEY_BLINK_DURATION_MIN = "blink_duration_min";
    static final String KEY_BLINK_DURATION_MAX = "blink_duration_max";
    static final String KEY_DOUBLE_BLINK_PROBABILITY = "double_blink_probability";
    static final String KEY_DOUBLE_BLINK_GAP_MIN = "double_blink_gap_min";
    static final String KEY_DOUBLE_BLINK_GAP_MAX = "double_blink_gap_max";
    static final String KEY_BUBBLE_ENABLED = "bubble_enabled";
    static final String KEY_BUBBLE_SHAPE = "bubble_shape";
    static final String KEY_BUBBLE_STROKE_COLOR = "bubble_stroke_color";
    static final String KEY_BUBBLE_STROKE_OPACITY = "bubble_stroke_opacity";
    static final String KEY_BUBBLE_BACKGROUND_COLOR = "bubble_background_color";
    static final String KEY_BUBBLE_BACKGROUND_OPACITY = "bubble_background_opacity";
    static final String KEY_BUBBLE_TEXT_COLOR = "bubble_text_color";
    static final String KEY_BUBBLE_FONT_FAMILY = "bubble_font_family";
    static final String KEY_BUBBLE_FONT_SIZE = "bubble_font_size";
    static final String KEY_BUBBLE_POSITION_X = "bubble_position_x";
    static final String KEY_BUBBLE_POSITION_Y = "bubble_position_y";
    static final String KEY_BUBBLE_SCALE = "bubble_scale";
    static final String KEY_BUBBLE_MIRRORED = "bubble_mirrored";
    static final String KEY_BUBBLE_POSITION_LOCKED = "bubble_position_locked";
    static final String KEY_BUBBLE_ANIMATION_MS = "bubble_animation_ms";
    static final String KEY_CAPTION_LANGUAGE = "caption_language";
    static final String KEY_OVERLAY_X = "overlay_x";
    static final String KEY_OVERLAY_Y = "overlay_y";

    static final int DEFAULT_THRESHOLD = 12;
    static final int DEFAULT_INPUT_GAIN_DB = 0;
    static final int DEFAULT_SAMPLING_HOLD_MS = 100;
    static final int DEFAULT_AVATAR_PERCENT = 100;
    static final int DEFAULT_AVATAR_OPACITY = 100;
    static final int DEFAULT_BACKGROUND_COLOR = Color.rgb(67, 183, 174);
    static final int DEFAULT_BACKGROUND_BLUR = 0;
    static final int DEFAULT_SHADOW_OPACITY = 20;
    static final int DEFAULT_SHADOW_BLUR = 50;
    static final float DEFAULT_SHAKE_X = 5f;
    static final float DEFAULT_SHAKE_Y = 5f;
    static final float DEFAULT_SHAKE_FREQUENCY = 12f;
    static final String DEFAULT_SHAKE_EASING = "ease-out";
    static final float DEFAULT_BLINK_INTERVAL_MIN = 3f;
    static final float DEFAULT_BLINK_INTERVAL_MAX = 5f;
    static final float DEFAULT_BLINK_DURATION_MIN = 0.1f;
    static final float DEFAULT_BLINK_DURATION_MAX = 0.3f;
    static final float DEFAULT_DOUBLE_BLINK_PROBABILITY = 10f;
    static final float DEFAULT_DOUBLE_BLINK_GAP_MIN = 0.3f;
    static final float DEFAULT_DOUBLE_BLINK_GAP_MAX = 0.5f;
    static final String DEFAULT_BUBBLE_SHAPE = "dialogue";
    static final boolean DEFAULT_BUBBLE_ENABLED = true;
    static final int DEFAULT_BUBBLE_STROKE_COLOR = Color.rgb(48, 42, 41);
    static final int DEFAULT_BUBBLE_STROKE_OPACITY = 100;
    static final int DEFAULT_BUBBLE_BACKGROUND_COLOR = Color.WHITE;
    static final int DEFAULT_BUBBLE_BACKGROUND_OPACITY = 100;
    static final int DEFAULT_BUBBLE_TEXT_COLOR = Color.rgb(29, 39, 38);
    static final String DEFAULT_BUBBLE_FONT_FAMILY = "sans";
    static final int DEFAULT_BUBBLE_FONT_SIZE = 17;
    static final float DEFAULT_BUBBLE_POSITION_X = 110f;
    static final float DEFAULT_BUBBLE_POSITION_Y = -190f;
    static final int DEFAULT_BUBBLE_SCALE = 75;
    static final int DEFAULT_BUBBLE_ANIMATION_MS = 720;
    static final int UNSET_POSITION = Integer.MIN_VALUE;

    private AppPreferences() {}

    static SharedPreferences get(Context context) {
        return context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    static UiTheme uiTheme(Context context) {
        return UiTheme.fromId(get(context).getString(KEY_UI_THEME, UiTheme.DEFAULT.id));
    }

    static int threshold(Context context) {
        return get(context).getInt(KEY_THRESHOLD, DEFAULT_THRESHOLD);
    }

    static boolean microphoneEnabled(Context context) {
        return get(context).getBoolean(KEY_MICROPHONE_ENABLED, true);
    }

    static int inputGainDb(Context context) {
        return Math.max(-15, Math.min(15,
                get(context).getInt(KEY_INPUT_GAIN_DB, DEFAULT_INPUT_GAIN_DB)));
    }

    static float inputGainLinear(Context context) {
        return (float) Math.pow(10d, inputGainDb(context) / 20d);
    }

    static int samplingHoldMs(Context context) {
        return get(context).getInt(KEY_SAMPLING_HOLD_MS, DEFAULT_SAMPLING_HOLD_MS);
    }

    static int avatarPercent(Context context) {
        return get(context).getInt(KEY_AVATAR_PERCENT, DEFAULT_AVATAR_PERCENT);
    }

    static int avatarOpacity(Context context) {
        return Math.max(0, Math.min(100,
                get(context).getInt(KEY_AVATAR_OPACITY, DEFAULT_AVATAR_OPACITY)));
    }

    static boolean overlayPositionLocked(Context context) {
        return get(context).getBoolean(KEY_OVERLAY_POSITION_LOCKED, false);
    }

    static boolean avatarMirrored(Context context) {
        return get(context).getBoolean(KEY_AVATAR_MIRRORED, false);
    }

    static float shakeX(Context context) {
        return get(context).getFloat(KEY_SHAKE_X, DEFAULT_SHAKE_X);
    }

    static float shakeY(Context context) {
        return get(context).getFloat(KEY_SHAKE_Y, DEFAULT_SHAKE_Y);
    }

    static float shakeFrequency(Context context) {
        return get(context).getFloat(KEY_SHAKE_FREQUENCY, DEFAULT_SHAKE_FREQUENCY);
    }

    static String shakeEasing(Context context) {
        return get(context).getString(KEY_SHAKE_EASING, DEFAULT_SHAKE_EASING);
    }

    static float blinkIntervalMin(Context context) {
        return get(context).getFloat(KEY_BLINK_INTERVAL_MIN, DEFAULT_BLINK_INTERVAL_MIN);
    }

    static float blinkIntervalMax(Context context) {
        return get(context).getFloat(KEY_BLINK_INTERVAL_MAX, DEFAULT_BLINK_INTERVAL_MAX);
    }

    static float blinkDurationMin(Context context) {
        return get(context).getFloat(KEY_BLINK_DURATION_MIN, DEFAULT_BLINK_DURATION_MIN);
    }

    static float blinkDurationMax(Context context) {
        return get(context).getFloat(KEY_BLINK_DURATION_MAX, DEFAULT_BLINK_DURATION_MAX);
    }

    static float doubleBlinkProbability(Context context) {
        return get(context).getFloat(KEY_DOUBLE_BLINK_PROBABILITY, DEFAULT_DOUBLE_BLINK_PROBABILITY);
    }

    static float doubleBlinkGapMin(Context context) {
        return get(context).getFloat(KEY_DOUBLE_BLINK_GAP_MIN, DEFAULT_DOUBLE_BLINK_GAP_MIN);
    }

    static float doubleBlinkGapMax(Context context) {
        return get(context).getFloat(KEY_DOUBLE_BLINK_GAP_MAX, DEFAULT_DOUBLE_BLINK_GAP_MAX);
    }

    static boolean bubbleEnabled(Context context) {
        return get(context).getBoolean(KEY_BUBBLE_ENABLED, DEFAULT_BUBBLE_ENABLED);
    }

    static void resetPositionAndSize(Context context) {
        get(context).edit()
                .putInt(KEY_AVATAR_PERCENT, DEFAULT_AVATAR_PERCENT)
                .remove(KEY_OVERLAY_X)
                .remove(KEY_OVERLAY_Y)
                .apply();
    }

    static void resetAll(Context context) {
        get(context).edit().clear().apply();
    }
}
