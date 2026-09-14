const MODEL_BASE = 'sva://app/_speech/k2-fsa/web-assembly-asr-sherpa-onnx-zh-en-paraformer/';

let recognizer = null;
let recognizerStream = null;
let activeUtteranceId = 0;
let lastPartial = '';
let heardVoice = false;
let chunksReceived = 0;
let voiceSamplesReceived = 0;
let decodeCalls = 0;
let maximumPeak = 0;
let voiceSumSquares = 0;
let runtimeResolve;
let runtimeReject;
const runtimeReady = new Promise((resolve, reject) => {
  runtimeResolve = resolve;
  runtimeReject = reject;
});

function postStatus(status, detail = '') {
  self.postMessage({ type: 'status', status, detail });
}

function recognizerConfig() {
  return {
    featConfig: { sampleRate: 16000, featureDim: 80 },
    modelConfig: {
      transducer: {
        encoder: '',
        decoder: '',
        joiner: ''
      },
      paraformer: { encoder: './encoder.onnx', decoder: './decoder.onnx' },
      zipformer2Ctc: { model: '' },
      nemoCtc: { model: '' },
      toneCtc: { model: '' },
      tokens: './tokens.txt',
      numThreads: 1,
      provider: 'cpu',
      debug: 0,
      modelType: '',
      modelingUnit: 'cjkchar',
      bpeVocab: ''
    },
    decodingMethod: 'greedy_search',
    maxActivePaths: 4,
    enableEndpoint: 1,
    rule1MinTrailingSilence: 1.4,
    rule2MinTrailingSilence: 0.65,
    rule3MinUtteranceLength: 5.5,
    hotwordsFile: '',
    hotwordsScore: 1.5,
    ctcFstDecoderConfig: { graph: '', maxActive: 3000 },
    ruleFsts: '',
    ruleFars: ''
  };
}

function resetStream() {
  try { recognizerStream?.free(); } catch {}
  recognizerStream = recognizer?.createStream() || null;
  lastPartial = '';
  heardVoice = false;
}

function decodeAvailable() {
  if (!recognizer || !recognizerStream) return '';
  while (recognizer.isReady(recognizerStream)) {
    recognizer.decode(recognizerStream);
    decodeCalls += 1;
  }
  return String(recognizer.getResult(recognizerStream)?.text || '').trim();
}

function publishResult(text, isFinal = false) {
  if (!text) return;
  self.postMessage({
    type: isFinal ? 'final' : 'partial',
    text,
    utteranceId: activeUtteranceId
  });
}

var Module = {
  mainScriptUrlOrBlob: `${MODEL_BASE}sherpa-onnx-wasm-main-asr.js`,
  locateFile(path) {
    return `${MODEL_BASE}${path}`;
  },
  setStatus(status) {
    if (status === 'Running...') postStatus('initializing', '正在初始化中英流式识别器…');
  },
  onRuntimeInitialized() {
    try {
      recognizer = createOnlineRecognizer(Module, recognizerConfig());
      resetStream();
      postStatus('ready', '中英 Paraformer 流式字幕已就绪 · 普通话优先');
      runtimeResolve();
    } catch (error) {
      runtimeReject(error);
      postStatus('error', `流式识别器初始化失败：${error?.message || '模型不可用'}`);
    }
  }
};

try {
  importScripts(`${MODEL_BASE}sherpa-onnx-asr.js`);
  importScripts(`${MODEL_BASE}sherpa-onnx-wasm-main-asr.js`);
} catch (error) {
  console.error('[streaming-speech-worker] bootstrap failed', error);
  runtimeReject(error);
  postStatus('error', `无法加载流式识别器：${error?.message || '请重新下载安装模型'}`);
}

self.onmessage = async (event) => {
  const message = event.data || {};
  if (message.type === 'stop') {
    if (recognizer) resetStream();
    postStatus('stopped', '字幕识别已停止');
    return;
  }
  if (message.type === 'reset') {
    if (recognizer) resetStream();
    return;
  }
  if (message.type !== 'audio' && message.type !== 'init') return;

  try {
    await runtimeReady;
    if (message.type === 'init') return;
    const samples = new Float32Array(message.audio || 0);
    if (!samples.length) return;
    chunksReceived += 1;
    if (message.voiceActive) {
      heardVoice = true;
      voiceSamplesReceived += samples.length;
      for (const sample of samples) {
        maximumPeak = Math.max(maximumPeak, Math.abs(sample));
        voiceSumSquares += sample * sample;
      }
      activeUtteranceId = Number(message.utteranceId) || activeUtteranceId || 1;
    } else if (!heardVoice) {
      return;
    }

    // The level gate only starts an utterance. Once started, keep feeding the
    // original waveform (including quiet phonemes and natural pauses) until the
    // recognizer declares an endpoint. Replacing low-level chunks with zeroes
    // caused clipped words, duplicate characters and unstable corrections.
    recognizerStream.acceptWaveform(16000, samples);
    const text = decodeAvailable();
    if (chunksReceived % 20 === 0) {
      self.postMessage({
        type: 'diagnostic', chunksReceived, voiceSamplesReceived, decodeCalls,
        maximumPeak,
        voiceRms: voiceSamplesReceived ? Math.sqrt(voiceSumSquares / voiceSamplesReceived) : 0,
        text, endpoint: recognizer.isEndpoint(recognizerStream)
      });
    }
    if (text && text !== lastPartial) {
      lastPartial = text;
      publishResult(text, false);
    }

    if (recognizer.isEndpoint(recognizerStream)) {
      if (text) publishResult(text, true);
      else if (lastPartial) publishResult(lastPartial, true);
      self.postMessage({
        type: 'idle',
        utteranceId: activeUtteranceId,
        continueListening: Boolean(message.voiceActive)
      });
      resetStream();
    }
  } catch (error) {
    postStatus('error', error?.message || '流式语音识别失败');
  }
};
