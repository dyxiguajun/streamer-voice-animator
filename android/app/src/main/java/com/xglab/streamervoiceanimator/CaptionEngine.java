package com.xglab.streamervoiceanimator;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.speech.ModelDownloadListener;
import android.speech.RecognitionListener;
import android.speech.RecognitionSupport;
import android.speech.RecognitionSupportCallback;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;

final class CaptionEngine implements SharedPreferences.OnSharedPreferenceChangeListener {
    private static final long CAPTION_RETENTION_MILLIS = 10_000L;
    interface Listener {
        void onCaptionFrame(CaptionFrame frame);
    }

    private static final CaptionEngine INSTANCE = new CaptionEngine();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Set<Listener> listeners = new CopyOnWriteArraySet<>();

    private Context appContext;
    private SpeechRecognizer recognizer;
    private OfflineCaptionRecognizer offlineRecognizer;
    private boolean usingOnDeviceRecognizer;
    private boolean usingOfflineRecognizer;
    private boolean recognitionActive;
    private boolean voiceActive;
    private boolean lastResultFinal;
    private boolean enabled;
    private long lastVoiceAt;
    private String rawText = "";
    private String displayText = "";
    private String status = "字幕已关闭";
    private int modelProgress;
    private boolean modelRecoveryRequested;
    private int consecutiveSystemErrors;

    private final Runnable hideFinishedCaption = () -> {
        if (voiceActive) return;
        rawText = "";
        displayText = "";
        lastResultFinal = false;
        publish();
    };

    private final Runnable voiceTimeout = () -> {
        if (SystemClock.uptimeMillis() - lastVoiceAt < 520L) return;
        voiceActive = false;
        publish();
    };

    private final Runnable restartRecognition = () -> {
        if (enabled) startListening();
    };

    static CaptionEngine get() {
        return INSTANCE;
    }

    void start(Context context) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post(() -> start(context));
            return;
        }
        Context nextContext = context.getApplicationContext();
        if (appContext == null) {
            appContext = nextContext;
            AppPreferences.get(appContext).registerOnSharedPreferenceChangeListener(this);
        }
        updateEnabledState();
    }

    void addListener(Listener listener) {
        listeners.add(listener);
        listener.onCaptionFrame(currentFrame());
    }

    void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    CaptionFrame currentFrame() {
        return currentDisplayFrame();
    }

    void requestModelDownload() {
        if (appContext != null && OfflineCaptionRecognizer.assetsAvailable(appContext)) {
            modelProgress = 100;
            status = "应用内置普通话优先的中英离线模型已就绪";
            publish();
            return;
        }
        if (appContext == null || Build.VERSION.SDK_INT < 33) {
            status = "当前 Android 版本由系统自动管理语音模型";
            publish();
            return;
        }
        ensureRecognizer();
        if (recognizer == null) return;
        Intent intent = createRecognizerIntent();
        status = "正在检查中文和英语识别能力";
        modelProgress = 0;
        publish();
        try {
            recognizer.checkRecognitionSupport(intent, appContext.getMainExecutor(),
                    new RecognitionSupportCallback() {
                    @Override
                    public void onSupportResult(RecognitionSupport support) {
                        if (!support.getInstalledOnDeviceLanguages().isEmpty()) {
                            modelProgress = 100;
                            status = "本地语音模型已就绪";
                            publish();
                        } else if (!support.getPendingOnDeviceLanguages().isEmpty()) {
                            status = "本地语音模型已在下载队列中";
                            publish();
                        } else if (!support.getSupportedOnDeviceLanguages().isEmpty()) {
                            triggerModelDownload(intent);
                        } else if (!support.getOnlineLanguages().isEmpty()) {
                            modelProgress = 100;
                            status = "系统在线中英识别可用，无需本地模型";
                            publish();
                        } else {
                            status = "当前语音服务不提供中文或英语模型";
                            publish();
                        }
                    }

                    @Override
                    public void onError(int error) {
                        triggerModelDownload(intent);
                    }
                    });
        } catch (RuntimeException error) {
            triggerModelDownload(intent);
        }
    }

    private void triggerModelDownload(Intent intent) {
        if (recognizer == null || appContext == null) return;
        status = "正在准备中英语音模型";
        publish();
        if (Build.VERSION.SDK_INT >= 34) {
            recognizer.triggerModelDownload(intent, appContext.getMainExecutor(),
                    new ModelDownloadListener() {
                        @Override public void onProgress(int completedPercent) {
                            modelProgress = Math.max(0, Math.min(100, completedPercent));
                            status = "正在准备中英语音模型";
                            publish();
                        }

                        @Override public void onScheduled() {
                            status = "模型下载已由 Android 排队";
                            publish();
                        }

                        @Override public void onSuccess() {
                            modelProgress = 100;
                            status = "中英语音模型已就绪";
                            publish();
                        }

                        @Override public void onError(int error) {
                            status = "本地模型不可用，继续使用系统在线识别（" + error + "）";
                            publish();
                        }
                    });
        } else {
            recognizer.triggerModelDownload(intent);
            status = "模型下载已交给 Android 系统";
            publish();
        }
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences sharedPreferences, String key) {
        if (key == null
                || AppPreferences.KEY_BUBBLE_ENABLED.equals(key)
                || AppPreferences.KEY_MICROPHONE_ENABLED.equals(key)
                || AppPreferences.KEY_CAPTION_LANGUAGE.equals(key)) {
            mainHandler.post(this::updateEnabledState);
        } else {
            publish();
        }
    }

    private void updateEnabledState() {
        if (appContext == null) return;
        boolean shouldEnable = AppPreferences.bubbleEnabled(appContext)
                && AppPreferences.microphoneEnabled(appContext)
                && appContext.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
        if (shouldEnable == enabled
                && (recognizer != null || offlineRecognizer != null || !shouldEnable)) return;
        enabled = shouldEnable;
        if (enabled) {
            status = "正在启动实时字幕";
            AvatarEngine.get().setSpeechRecognitionActive(true);
            ensureRecognizer();
            startListening();
        } else {
            stopAndDestroyRecognizer();
            voiceActive = false;
            recognitionActive = false;
            rawText = "";
            displayText = "";
            lastResultFinal = false;
            status = AppPreferences.bubbleEnabled(appContext)
                    ? "需要麦克风权限才能生成字幕"
                    : "字幕已关闭";
            AvatarEngine.get().setSpeechRecognitionActive(false);
            publish();
        }
    }

    private void ensureRecognizer() {
        if (recognizer != null || offlineRecognizer != null || appContext == null) return;
        if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
            switchToOfflineRecognizer("系统没有语音服务，已切换应用内置中英离线识别");
            return;
        }
        usingOfflineRecognizer = false;
        usingOnDeviceRecognizer = false;
        try {
            recognizer = SpeechRecognizer.createSpeechRecognizer(appContext);
        } catch (RuntimeException error) {
            if (Build.VERSION.SDK_INT >= 31
                    && SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext)) {
                usingOnDeviceRecognizer = true;
                recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(appContext);
            } else {
                switchToOfflineRecognizer("系统语音服务无法连接，已切换应用内置中英离线识别");
                return;
            }
        }
        recognizer.setRecognitionListener(new RecognitionCallbacks());
    }

    private void startListening() {
        if (!enabled || appContext == null) return;
        ensureRecognizer();
        if (usingOfflineRecognizer && offlineRecognizer != null) {
            recognitionActive = true;
            status = "应用内置普通话/英语离线字幕正在启动";
            offlineRecognizer.start();
            publish();
            return;
        }
        if (recognizer == null) return;
        mainHandler.removeCallbacks(restartRecognition);
        try {
            recognitionActive = true;
            status = usingOnDeviceRecognizer ? "本地中英字幕已就绪" : "中英字幕已就绪";
            recognizer.startListening(createRecognizerIntent());
            publish();
        } catch (RuntimeException error) {
            recognitionActive = false;
            status = "语音识别正在重试";
            publish();
            scheduleRestart(700L);
        }
    }

    private Intent createRecognizerIntent() {
        String language = AppPreferences.get(appContext)
                .getString(AppPreferences.KEY_CAPTION_LANGUAGE, "auto");
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, usingOnDeviceRecognizer)
                .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 350L)
                .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 520L)
                .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 320L);
        if ("en-US".equals(language)) {
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US");
        } else {
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN");
        }
        if (Build.VERSION.SDK_INT >= 33) {
            intent.putExtra(RecognizerIntent.EXTRA_ENABLE_FORMATTING,
                    RecognizerIntent.FORMATTING_OPTIMIZE_LATENCY);
            intent.putExtra(RecognizerIntent.EXTRA_HIDE_PARTIAL_TRAILING_PUNCTUATION, true);
        }
        if (Build.VERSION.SDK_INT >= 34 && "auto".equals(language)) {
            ArrayList<String> languages = new ArrayList<>(Arrays.asList("zh-CN", "en-US"));
            intent.putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_DETECTION, true);
            intent.putStringArrayListExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_DETECTION_ALLOWED_LANGUAGES,
                    languages
            );
        }
        return intent;
    }

    private void stopAndDestroyRecognizer() {
        mainHandler.removeCallbacks(restartRecognition);
        mainHandler.removeCallbacks(voiceTimeout);
        mainHandler.removeCallbacks(hideFinishedCaption);
        if (recognizer != null) {
            try { recognizer.cancel(); } catch (RuntimeException ignored) {}
            recognizer.destroy();
            recognizer = null;
        }
        if (offlineRecognizer != null) {
            offlineRecognizer.release();
            offlineRecognizer = null;
        }
        usingOfflineRecognizer = false;
    }

    private void fallbackToOnlineRecognizer() {
        if (!usingOnDeviceRecognizer || appContext == null) return;
        stopAndDestroyRecognizer();
        usingOnDeviceRecognizer = false;
        recognizer = SpeechRecognizer.createSpeechRecognizer(appContext);
        recognizer.setRecognitionListener(new RecognitionCallbacks());
    }

    private void scheduleRestart(long delayMs) {
        mainHandler.removeCallbacks(restartRecognition);
        if (enabled) mainHandler.postDelayed(restartRecognition, delayMs);
    }

    private void switchToOfflineRecognizer(String nextStatus) {
        if (appContext == null || usingOfflineRecognizer) return;
        if (!OfflineCaptionRecognizer.assetsAvailable(appContext)) {
            status = "设备没有系统语音服务，且应用内离线模型缺失";
            recognitionActive = false;
            publish();
            return;
        }
        mainHandler.removeCallbacks(restartRecognition);
        if (recognizer != null) {
            try { recognizer.cancel(); } catch (RuntimeException ignored) {}
            recognizer.destroy();
            recognizer = null;
        }
        usingOnDeviceRecognizer = false;
        usingOfflineRecognizer = true;
        consecutiveSystemErrors = 0;
        status = nextStatus;
        modelProgress = 100;
        offlineRecognizer = new OfflineCaptionRecognizer(appContext, new OfflineCaptionCallbacks());
        recognitionActive = true;
        offlineRecognizer.start();
        publish();
    }

    private void markVoiceActive() {
        long now = SystemClock.uptimeMillis();
        mainHandler.removeCallbacks(hideFinishedCaption);
        // Only retire the previous bubble after an utterance was actually finalized.
        // A short dip below the level threshold must not reset an in-progress partial
        // result, otherwise fast speech flickers and appears to start a new line midway.
        if (!voiceActive && lastResultFinal) {
            rawText = "";
            displayText = "";
            lastResultFinal = false;
        }
        voiceActive = true;
        lastVoiceAt = now;
        mainHandler.removeCallbacks(voiceTimeout);
        mainHandler.postDelayed(voiceTimeout, 540L);
        publish();
    }

    private void updateRecognizedText(Bundle bundle, boolean finalResult) {
        ArrayList<String> alternatives = bundle.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        if (alternatives == null || alternatives.isEmpty()) return;
        String candidate = alternatives.get(0) == null ? "" : alternatives.get(0).trim();
        float[] confidence = bundle.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES);
        float score = confidence == null || confidence.length == 0 ? -1f : confidence[0];
        updateRecognizedText(candidate, score, finalResult);
    }

    private void updateRecognizedText(String candidate, float score, boolean finalResult) {
        candidate = candidate == null ? "" : candidate.trim();
        if (!isUsefulResult(candidate, score, finalResult)) return;
        rawText = candidate;
        SensitiveWordFilter filter = SensitiveWordFilter.get(appContext);
        String safeCandidate = filter.prepareForDisplay(candidate, finalResult);
        displayText = filter.filter(formatForBubble(safeCandidate, finalResult));
        lastResultFinal = finalResult;
        publish();
        mainHandler.removeCallbacks(hideFinishedCaption);
        if (finalResult) {
            mainHandler.postDelayed(hideFinishedCaption, CAPTION_RETENTION_MILLIS);
        }
    }

    private boolean isUsefulResult(String candidate, float confidence, boolean finalResult) {
        if (candidate.isEmpty() || candidate.length() > 360) return false;
        if (finalResult && confidence >= 0f && confidence < 0.12f) return false;
        String compact = candidate.toLowerCase(Locale.ROOT).replaceAll("[\\s,.，。!?！？…]", "");
        if (compact.length() < 1) return false;
        if (compact.matches("^(.{1,4})\\1{4,}$")) return false;
        String[] words = candidate.toLowerCase(Locale.ROOT).split("[\\s,，.]+");
        if (words.length >= 6) {
            int sameAsFirst = 0;
            for (String word : words) if (word.equals(words[0])) sameAsFirst++;
            if (sameAsFirst >= Math.ceil(words.length * 0.7)) return false;
        }
        return true;
    }

    private String formatForBubble(String source, boolean finalResult) {
        String normalized = source.trim().replaceAll("\\s+", " ");
        boolean containsCjk = normalized.matches(".*[\\u3400-\\u9FFF].*");
        String result = recentCaptionWindow(normalized, 100);
        if (finalResult && !result.isEmpty() && !result.matches(".*[,，.。!?！？]$")) {
            result += containsCjk ? "。" : ".";
        }
        return result;
    }

    private String recentCaptionWindow(String source, int maximumLength) {
        if (source.length() <= maximumLength) return source;
        int cutoff = source.length() - maximumLength;
        int boundary = -1;
        String punctuation = "，,。.!！?？；;：:";
        for (int index = cutoff; index < source.length(); index++) {
            if (punctuation.indexOf(source.charAt(index)) >= 0) {
                boundary = index + 1;
                break;
            }
        }
        if (boundary < 0) {
            int whitespace = source.indexOf(' ', cutoff);
            boundary = whitespace >= 0 ? whitespace + 1 : cutoff;
        }
        return source.substring(Math.min(boundary, source.length())).trim();
    }

    private CaptionFrame currentDisplayFrame() {
        String shown = displayText;
        if (voiceActive && recognitionActive) {
            shown = shown.replaceAll("…+$", "") + "…";
        }
        return new CaptionFrame(shown, voiceActive, recognitionActive, status, modelProgress);
    }

    private void publish() {
        CaptionFrame frame = currentDisplayFrame();
        for (Listener listener : listeners) listener.onCaptionFrame(frame);
    }

    private final class RecognitionCallbacks implements RecognitionListener {
        @Override public void onReadyForSpeech(Bundle params) {
            recognitionActive = true;
            status = usingOnDeviceRecognizer ? "本地中英字幕已就绪" : "中英字幕已就绪";
            publish();
        }

        @Override public void onBeginningOfSpeech() {
            markVoiceActive();
        }

        @Override public void onRmsChanged(float rmsdB) {
            float level = Math.max(0f, Math.min(100f,
                    (rmsdB + 2f) * 7.5f * AppPreferences.inputGainLinear(appContext)));
            AvatarEngine.get().acceptNormalizedSpeechLevel(level);
            if (level >= AppPreferences.threshold(appContext)) markVoiceActive();
        }

        @Override public void onBufferReceived(byte[] buffer) {}

        @Override public void onEndOfSpeech() {
            voiceActive = false;
            publish();
            if (!displayText.isEmpty()) {
                mainHandler.removeCallbacks(hideFinishedCaption);
                mainHandler.postDelayed(hideFinishedCaption, CAPTION_RETENTION_MILLIS);
            }
        }

        @Override public void onError(int error) {
            recognitionActive = false;
            voiceActive = false;
            boolean systemServiceFailure = error == SpeechRecognizer.ERROR_CLIENT
                    || error == SpeechRecognizer.ERROR_SERVER
                    || error == SpeechRecognizer.ERROR_SERVER_DISCONNECTED;
            if (systemServiceFailure) consecutiveSystemErrors++;
            else if (error != SpeechRecognizer.ERROR_RECOGNIZER_BUSY) consecutiveSystemErrors = 0;
            if ((systemServiceFailure && consecutiveSystemErrors >= 2)
                    || error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED
                    || error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE) {
                switchToOfflineRecognizer("系统识别不可用，已切换应用内置中英离线识别");
                return;
            } else if (usingOnDeviceRecognizer && (error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED
                    || error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE)) {
                fallbackToOnlineRecognizer();
                status = "本地模型不可用，已切换系统在线识别";
            } else if ((error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED
                    || error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE)
                    && !modelRecoveryRequested) {
                modelRecoveryRequested = true;
                status = "缺少当前语言模型，正在检查可用链路";
                requestModelDownload();
            } else if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                status = "需要麦克风权限才能生成字幕";
                enabled = false;
            } else {
                status = "字幕识别正在重试";
            }
            publish();
            if (!displayText.isEmpty()) {
                mainHandler.removeCallbacks(hideFinishedCaption);
                mainHandler.postDelayed(hideFinishedCaption, CAPTION_RETENTION_MILLIS);
            }
            long retryDelay = error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ? 900L
                    : (error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED
                    || error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE) ? 1800L : 260L;
            scheduleRestart(retryDelay);
        }

        @Override public void onResults(Bundle results) {
            updateRecognizedText(results, true);
            consecutiveSystemErrors = 0;
            modelRecoveryRequested = false;
            recognitionActive = false;
            voiceActive = false;
            publish();
            scheduleRestart(120L);
        }

        @Override public void onPartialResults(Bundle partialResults) {
            updateRecognizedText(partialResults, false);
        }

        @Override public void onEvent(int eventType, Bundle params) {}
    }

    private final class OfflineCaptionCallbacks implements OfflineCaptionRecognizer.Listener {
        @Override public void onReady() {
            if (!enabled || !usingOfflineRecognizer) return;
            recognitionActive = true;
            modelProgress = 100;
            status = "应用内置普通话/英语离线字幕已就绪";
            publish();
        }

        @Override public void onLevel(float level) {
            if (!enabled || !usingOfflineRecognizer) return;
            AvatarEngine.get().acceptNormalizedSpeechLevel(level);
            if (level >= AppPreferences.threshold(appContext)) markVoiceActive();
        }

        @Override public void onPartial(String text) {
            if (!enabled || !usingOfflineRecognizer) return;
            updateRecognizedText(text, -1f, false);
        }

        @Override public void onFinal(String text) {
            if (!enabled || !usingOfflineRecognizer) return;
            updateRecognizedText(text, -1f, true);
            voiceActive = false;
            publish();
        }

        @Override public void onError(String message) {
            if (!enabled || !usingOfflineRecognizer) return;
            recognitionActive = false;
            voiceActive = false;
            status = "应用内离线识别暂时不可用：" + message;
            publish();
            mainHandler.postDelayed(() -> {
                if (!enabled || !usingOfflineRecognizer) return;
                offlineRecognizer = new OfflineCaptionRecognizer(appContext,
                        new OfflineCaptionCallbacks());
                startListening();
            }, 1200L);
        }
    }
}
