package com.xglab.streamervoiceanimator;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.util.Random;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.atomic.AtomicBoolean;

final class AvatarEngine {
    interface Listener {
        void onAvatarFrame(AvatarFrame frame);
    }

    private static final int SAMPLE_RATE = 44_100;
    private static final int MAX_LEVEL_UPDATES_PER_SECOND = 90;
    private static final AvatarEngine INSTANCE = new AvatarEngine();

    private final Set<Listener> listeners = new CopyOnWriteArraySet<>();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Random random = new Random();
    private final AtomicBoolean audioRunning = new AtomicBoolean(false);

    private Context appContext;
    private volatile float currentLevel;
    private volatile boolean mouthOpen;
    private volatile long mouthHoldUntil;
    private volatile boolean speechRecognitionActive;
    private boolean eyesClosed;
    private float shakeX;
    private float shakeY;
    private float shakeStartX;
    private float shakeStartY;
    private float shakeTargetX;
    private float shakeTargetY;
    private long shakeTransitionStartedAt;
    private long shakeTransitionDuration;
    private long nextShakeAt;
    private boolean animationStarted;

    private final Runnable frameTicker = new Runnable() {
        @Override
        public void run() {
            if (appContext == null) return;
            long now = SystemClock.uptimeMillis();
            boolean shouldOpen = AppPreferences.microphoneEnabled(appContext)
                    && (currentLevel >= AppPreferences.threshold(appContext)
                    || now < mouthHoldUntil);
            mouthOpen = shouldOpen;

            if (mouthOpen) {
                float frequency = Math.max(0.1f, AppPreferences.shakeFrequency(appContext));
                if (now >= nextShakeAt) {
                    updateInterpolatedShake(now);
                    float limitX = Math.max(0f, AppPreferences.shakeX(appContext));
                    float limitY = Math.max(0f, AppPreferences.shakeY(appContext));
                    long interval = Math.max(1L, (long) (1000f / frequency));
                    shakeStartX = shakeX;
                    shakeStartY = shakeY;
                    shakeTargetX = randomBetween(-limitX, limitX);
                    shakeTargetY = randomBetween(-limitY, limitY);
                    shakeTransitionStartedAt = now;
                    shakeTransitionDuration = "none".equals(AppPreferences.shakeEasing(appContext))
                            ? 0L
                            : Math.max(16L, (long) (interval * 0.82f));
                    nextShakeAt = now + interval;
                }
                updateInterpolatedShake(now);
            } else {
                resetShake(now);
                nextShakeAt = now;
            }

            AvatarFrame frame = new AvatarFrame(eyesClosed, mouthOpen, currentLevel, shakeX, shakeY);
            for (Listener listener : listeners) listener.onAvatarFrame(frame);
            mainHandler.postDelayed(this, 1000L / 60L);
        }
    };

    private final Runnable scheduleBlink = new Runnable() {
        @Override
        public void run() {
            if (appContext == null) return;
            beginBlink(random.nextFloat() * 100f
                    < AppPreferences.doubleBlinkProbability(appContext));
        }
    };

    static AvatarEngine get() {
        return INSTANCE;
    }

    synchronized void start(Context context) {
        appContext = context.getApplicationContext();
        if (!animationStarted) {
            animationStarted = true;
            mainHandler.post(frameTicker);
            scheduleNextBlink();
        }
        startAudioIfPermitted();
    }

    synchronized void startAudioIfPermitted() {
        if (appContext == null || audioRunning.get() || speechRecognitionActive) return;
        if (!AppPreferences.microphoneEnabled(appContext)) return;
        if (appContext.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return;
        audioRunning.set(true);
        Thread audioThread = new Thread(this::captureAudio, "AvatarAudioLevel");
        audioThread.setDaemon(true);
        audioThread.start();
    }

    void addListener(Listener listener) {
        listeners.add(listener);
        listener.onAvatarFrame(new AvatarFrame(eyesClosed, mouthOpen, currentLevel, shakeX, shakeY));
    }

    void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    synchronized void setSpeechRecognitionActive(boolean active) {
        speechRecognitionActive = active;
        if (active) {
            audioRunning.set(false);
        } else {
            mainHandler.postDelayed(this::startAudioIfPermitted, 180L);
        }
    }

    void acceptSpeechLevel(float recognizerRmsDb) {
        if (!speechRecognitionActive || appContext == null) return;
        float measured = Math.max(0f, Math.min(100f, (recognizerRmsDb + 2f) * 7.5f));
        acceptNormalizedSpeechLevel(measured);
    }

    void acceptNormalizedSpeechLevel(float measuredLevel) {
        if (!speechRecognitionActive || appContext == null) return;
        float measured = Math.max(0f, Math.min(100f, measuredLevel));
        currentLevel = currentLevel * 0.38f + measured * 0.62f;
        if (currentLevel >= AppPreferences.threshold(appContext)) {
            mouthHoldUntil = SystemClock.uptimeMillis() + AppPreferences.samplingHoldMs(appContext);
        }
    }

    private void captureAudio() {
        int channel = AudioFormat.CHANNEL_IN_MONO;
        int encoding = AudioFormat.ENCODING_PCM_16BIT;
        int minimum = AudioRecord.getMinBufferSize(SAMPLE_RATE, channel, encoding);
        int readSamples = Math.max(1, SAMPLE_RATE / MAX_LEVEL_UPDATES_PER_SECOND);
        int bufferBytes = Math.max(minimum, readSamples * 2 * 4);
        AudioRecord recorder = null;
        try {
            recorder = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    SAMPLE_RATE, channel, encoding, bufferBytes);
            if (recorder.getState() != AudioRecord.STATE_INITIALIZED) return;
            short[] buffer = new short[readSamples];
            recorder.startRecording();
            while (audioRunning.get() && !speechRecognitionActive
                    && AppPreferences.microphoneEnabled(appContext)) {
                int read = recorder.read(buffer, 0, buffer.length, AudioRecord.READ_BLOCKING);
                if (read <= 0) continue;
                double sum = 0d;
                float inputGain = AppPreferences.inputGainLinear(appContext);
                for (int i = 0; i < read; i++) {
                    double normalized = buffer[i] / 32768d * inputGain;
                    sum += normalized * normalized;
                }
                float rms = (float) Math.sqrt(sum / read);
                float measured = Math.min(100f, rms * 260f);
                currentLevel = currentLevel * 0.42f + measured * 0.58f;
                if (currentLevel >= AppPreferences.threshold(appContext)) {
                    mouthHoldUntil = SystemClock.uptimeMillis()
                            + AppPreferences.samplingHoldMs(appContext);
                }
            }
        } catch (SecurityException | IllegalStateException ignored) {
            currentLevel = 0f;
        } finally {
            if (recorder != null) {
                try { recorder.stop(); } catch (Exception ignored) {}
                recorder.release();
            }
            audioRunning.set(false);
        }
    }

    private void beginBlink(boolean doubleBlink) {
        eyesClosed = true;
        long closeDuration = randomMillis(
                AppPreferences.blinkDurationMin(appContext),
                AppPreferences.blinkDurationMax(appContext)
        );
        mainHandler.postDelayed(() -> {
            eyesClosed = false;
            if (doubleBlink) {
                mainHandler.postDelayed(() -> {
                    eyesClosed = true;
                    mainHandler.postDelayed(() -> {
                        eyesClosed = false;
                        scheduleNextBlink();
                    }, randomMillis(
                            AppPreferences.blinkDurationMin(appContext),
                            AppPreferences.blinkDurationMax(appContext)
                    ));
                }, randomMillis(
                        AppPreferences.doubleBlinkGapMin(appContext),
                        AppPreferences.doubleBlinkGapMax(appContext)
                ));
            } else {
                scheduleNextBlink();
            }
        }, closeDuration);
    }

    private void scheduleNextBlink() {
        mainHandler.removeCallbacks(scheduleBlink);
        mainHandler.postDelayed(scheduleBlink, randomMillis(
                AppPreferences.blinkIntervalMin(appContext),
                AppPreferences.blinkIntervalMax(appContext)
        ));
    }

    private long randomMillis(float minimumSeconds, float maximumSeconds) {
        float low = Math.max(0.01f, Math.min(minimumSeconds, maximumSeconds));
        float high = Math.max(low, Math.max(minimumSeconds, maximumSeconds));
        return Math.max(1L, (long) (randomBetween(low, high) * 1000f));
    }

    private float randomBetween(float minimum, float maximum) {
        return minimum + random.nextFloat() * (maximum - minimum);
    }

    private void updateInterpolatedShake(long now) {
        if (shakeTransitionDuration <= 0L) {
            shakeX = shakeTargetX;
            shakeY = shakeTargetY;
            return;
        }
        float progress = Math.min(1f,
                Math.max(0f, (now - shakeTransitionStartedAt) / (float) shakeTransitionDuration));
        String easing = AppPreferences.shakeEasing(appContext);
        float eased;
        if ("ease-in".equals(easing)) {
            eased = progress * progress;
        } else if ("ease-out".equals(easing)) {
            float remaining = 1f - progress;
            eased = 1f - remaining * remaining * remaining;
        } else {
            eased = progress;
        }
        shakeX = shakeStartX + (shakeTargetX - shakeStartX) * eased;
        shakeY = shakeStartY + (shakeTargetY - shakeStartY) * eased;
    }

    private void resetShake(long now) {
        shakeX = 0f;
        shakeY = 0f;
        shakeStartX = 0f;
        shakeStartY = 0f;
        shakeTargetX = 0f;
        shakeTargetY = 0f;
        shakeTransitionStartedAt = now;
        shakeTransitionDuration = 0L;
    }
}
