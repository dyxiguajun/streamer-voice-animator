package com.xglab.streamervoiceanimator;

import android.content.Context;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;

final class AdvancedHaptics {
    private AdvancedHaptics() {}

    static void settings(Context context) {
        vibrate(context, new long[]{0, 24}, new int[]{0, 205});
    }

    static void saved(Context context) {
        // A crisp first knock followed by a softer, spring-like settling pulse.
        vibrate(context,
                new long[]{0, 25, 34, 12, 14, 17, 20},
                new int[]{0, 225, 0, 72, 112, 66, 26});
    }

    static void notSaved(Context context) {
        // A low, short pulse that fades instead of stopping abruptly.
        vibrate(context,
                new long[]{0, 12, 16, 21, 27, 34},
                new int[]{0, 82, 61, 39, 20, 7});
    }

    private static void vibrate(Context context, long[] timings, int[] amplitudes) {
        Vibrator vibrator = getVibrator(context);
        if (vibrator == null || !vibrator.hasVibrator() || !vibrator.hasAmplitudeControl()) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createWaveform(timings, amplitudes, -1));
        }
    }

    private static Vibrator getVibrator(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            VibratorManager manager = context.getSystemService(VibratorManager.class);
            return manager == null ? null : manager.getDefaultVibrator();
        }
        return (Vibrator) context.getSystemService(Context.VIBRATOR_SERVICE);
    }
}
