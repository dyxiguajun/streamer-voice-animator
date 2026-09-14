package com.xglab.streamervoiceanimator;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.AssetManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import com.k2fsa.sherpa.onnx.EndpointConfig;
import com.k2fsa.sherpa.onnx.EndpointRule;
import com.k2fsa.sherpa.onnx.FeatureConfig;
import com.k2fsa.sherpa.onnx.OnlineModelConfig;
import com.k2fsa.sherpa.onnx.OnlineRecognizer;
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig;
import com.k2fsa.sherpa.onnx.OnlineStream;
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig;

import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * App-bundled streaming Mandarin/English recognizer for Android builds whose ROM does not
 * register an android.speech RecognitionService (common on mainland-China devices).
 */
final class OfflineCaptionRecognizer {
    interface Listener {
        void onReady();
        void onLevel(float level);
        void onPartial(String text);
        void onFinal(String text);
        void onError(String message);
    }

    private static final int SAMPLE_RATE = 16_000;
    private static final String MODEL_DIR = "offline-speech/";
    private static final String ENCODER = MODEL_DIR + "encoder-epoch-99-avg-1.int8.onnx";
    private static final String DECODER = MODEL_DIR + "decoder-epoch-99-avg-1.int8.onnx";
    private static final String JOINER = MODEL_DIR + "joiner-epoch-99-avg-1.int8.onnx";
    private static final String TOKENS = MODEL_DIR + "tokens.txt";

    private final Context appContext;
    private final Listener listener;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile AudioRecord audioRecord;
    private volatile OnlineRecognizer recognizer;
    private volatile OnlineStream stream;

    OfflineCaptionRecognizer(Context context, Listener listener) {
        appContext = context.getApplicationContext();
        this.listener = listener;
    }

    static boolean assetsAvailable(Context context) {
        try (InputStream ignored = context.getAssets().open(TOKENS)) {
            return true;
        } catch (IOException error) {
            return false;
        }
    }

    void start() {
        if (!running.compareAndSet(false, true)) return;
        Thread worker = new Thread(this::recognizeLoop, "OfflineCaptionRecognizer");
        worker.setDaemon(true);
        worker.start();
    }

    void stop() {
        running.set(false);
        AudioRecord recorder = audioRecord;
        if (recorder != null) {
            try { recorder.stop(); } catch (RuntimeException ignored) {}
        }
    }

    void release() {
        stop();
    }

    private void recognizeLoop() {
        String lastText = "";
        long lastLoudAt = 0L;
        long lastTextChangedAt = 0L;
        boolean heardVoice = false;
        try {
            if (appContext.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED) {
                throw new SecurityException("缺少麦克风权限");
            }
            recognizer = createRecognizer(appContext.getAssets());
            stream = recognizer.createStream("");

            int minimumBytes = AudioRecord.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
            );
            int samplesPerRead = SAMPLE_RATE / 10;
            audioRecord = new AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    Math.max(minimumBytes, samplesPerRead * 2 * 4)
            );
            if (audioRecord.getState() != AudioRecord.STATE_INITIALIZED) {
                throw new IllegalStateException("无法初始化麦克风");
            }
            audioRecord.startRecording();
            post(listener::onReady);

            short[] pcm = new short[samplesPerRead];
            while (running.get()) {
                int read = audioRecord.read(pcm, 0, pcm.length, AudioRecord.READ_BLOCKING);
                if (read <= 0) continue;
                float[] samples = new float[read];
                double sum = 0d;
                float inputGain = AppPreferences.inputGainLinear(appContext);
                for (int index = 0; index < read; index++) {
                    float value = Math.max(-1f, Math.min(1f,
                            pcm[index] / 32768f * inputGain));
                    samples[index] = value;
                    sum += value * value;
                }
                float rms = (float) Math.sqrt(sum / Math.max(1, read));
                float level = Math.min(100f, rms * 260f);
                long now = SystemClock.uptimeMillis();
                float voiceGate = Math.max(0.8f, AppPreferences.threshold(appContext) * 0.45f);
                if (level >= voiceGate) {
                    heardVoice = true;
                    lastLoudAt = now;
                }
                post(() -> listener.onLevel(level));

                OnlineStream activeStream = stream;
                OnlineRecognizer activeRecognizer = recognizer;
                if (activeStream == null || activeRecognizer == null) break;
                activeStream.acceptWaveform(samples, SAMPLE_RATE);
                while (activeRecognizer.isReady(activeStream)) {
                    activeRecognizer.decode(activeStream);
                }
                String text = activeRecognizer.getResult(activeStream).getText().trim();
                if (!text.equals(lastText)) {
                    lastText = text;
                    lastTextChangedAt = now;
                    if (!text.isEmpty()) {
                        String partial = text;
                        post(() -> listener.onPartial(partial));
                    }
                }
                boolean naturalEndpoint = activeRecognizer.isEndpoint(activeStream);
                boolean quietEndpoint = heardVoice && !lastText.isEmpty()
                        && now - lastLoudAt >= 680L
                        && now - lastTextChangedAt >= 320L;
                if (naturalEndpoint || quietEndpoint) {
                    if (!lastText.isEmpty()) {
                        String completed = lastText;
                        post(() -> listener.onFinal(completed));
                    }
                    activeRecognizer.reset(activeStream);
                    lastText = "";
                    heardVoice = false;
                    lastLoudAt = 0L;
                    lastTextChangedAt = 0L;
                }
            }
        } catch (Throwable error) {
            if (running.get()) {
                String detail = error.getMessage();
                post(() -> listener.onError(detail == null ? "离线识别初始化失败" : detail));
            }
        } finally {
            running.set(false);
            AudioRecord recorder = audioRecord;
            audioRecord = null;
            if (recorder != null) {
                try { recorder.stop(); } catch (RuntimeException ignored) {}
                recorder.release();
            }
            OnlineStream activeStream = stream;
            stream = null;
            if (activeStream != null) activeStream.release();
            OnlineRecognizer activeRecognizer = recognizer;
            recognizer = null;
            if (activeRecognizer != null) activeRecognizer.release();
        }
    }

    private OnlineRecognizer createRecognizer(AssetManager assets) {
        FeatureConfig featureConfig = new FeatureConfig();
        featureConfig.setSampleRate(SAMPLE_RATE);
        featureConfig.setFeatureDim(80);
        featureConfig.setDither(0f);

        OnlineTransducerModelConfig transducer = new OnlineTransducerModelConfig();
        transducer.setEncoder(ENCODER);
        transducer.setDecoder(DECODER);
        transducer.setJoiner(JOINER);

        OnlineModelConfig modelConfig = new OnlineModelConfig();
        modelConfig.setTransducer(transducer);
        modelConfig.setTokens(TOKENS);
        modelConfig.setNumThreads(Math.max(1,
                Math.min(4, Runtime.getRuntime().availableProcessors() / 2)));
        modelConfig.setProvider("cpu");
        modelConfig.setModelType("zipformer");
        modelConfig.setDebug(false);

        EndpointConfig endpoint = new EndpointConfig(
                new EndpointRule(false, 1.8f, 0f),
                new EndpointRule(true, 0.55f, 0f),
                new EndpointRule(false, 0f, 14f)
        );
        OnlineRecognizerConfig config = new OnlineRecognizerConfig();
        config.setFeatConfig(featureConfig);
        config.setModelConfig(modelConfig);
        config.setEndpointConfig(endpoint);
        config.setEnableEndpoint(true);
        config.setDecodingMethod("modified_beam_search");
        config.setMaxActivePaths(4);
        return new OnlineRecognizer(assets, config);
    }

    private void post(Runnable runnable) {
        mainHandler.post(runnable);
    }
}
