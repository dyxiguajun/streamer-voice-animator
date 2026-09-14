import {
  AutomaticSpeechRecognitionPipeline,
  WhisperFeatureExtractor,
  WhisperForConditionalGeneration,
  WhisperProcessor,
  WhisperTokenizer,
  env
} from './vendor/transformers.web.min.js';

const MODEL_ID = 'onnx-community/whisper-base';
const wasmModuleUrl = new URL('./vendor/ort-wasm-simd-threaded.jsep.mjs', import.meta.url).href;
const wasmBinaryUrl = new URL('./vendor/ort-wasm-simd-threaded.jsep.wasm', import.meta.url).href;

env.allowLocalModels = false;
env.allowRemoteModels = true;
env.remoteHost = 'sva://model/';
env.useBrowserCache = false;
env.backends.onnx.wasm.wasmPaths = { mjs: wasmModuleUrl, wasm: wasmBinaryUrl };
env.backends.onnx.wasm.numThreads = 1;

let transcriber = null;
let loadingPromise = null;
let operationGeneration = 0;

function postStatus(status, detail = '') {
  self.postMessage({ type: 'status', status, detail });
}

async function disposeTranscriber() {
  const current = transcriber;
  transcriber = null;
  if (typeof current?.dispose === 'function') {
    try { await current.dispose(); } catch {}
  }
}

async function createTranscriber() {
  if (transcriber) return transcriber;
  if (loadingPromise) return loadingPromise;
  const generation = operationGeneration;
  loadingPromise = (async () => {
    postStatus('loading', '正在加载本地语音模型…');
    const sharedOptions = { device: 'wasm', dtype: 'q4' };
    const localBase = `${env.remoteHost}${MODEL_ID}/resolve/main/`;
    const [tokenizerJson, tokenizerConfig, featureExtractorConfig, model] = await Promise.all([
      fetch(`${localBase}tokenizer.json`).then((response) => response.json()),
      fetch(`${localBase}tokenizer_config.json`).then((response) => response.json()),
      fetch(`${localBase}preprocessor_config.json`).then((response) => response.json()),
      WhisperForConditionalGeneration.from_pretrained(MODEL_ID, sharedOptions)
    ]);
    const tokenizer = new WhisperTokenizer(tokenizerJson, tokenizerConfig);
    const featureExtractor = new WhisperFeatureExtractor(featureExtractorConfig);
    const processor = new WhisperProcessor({}, { tokenizer, feature_extractor: featureExtractor }, null);
    const created = new AutomaticSpeechRecognitionPipeline({
      task: 'automatic-speech-recognition',
      model,
      tokenizer,
      processor
    });
    if (generation !== operationGeneration) {
      if (typeof created?.dispose === 'function') await created.dispose();
      return null;
    }
    transcriber = created;
    postStatus('ready', '整句校正器已就绪');
    return transcriber;
  })().catch((error) => {
    postStatus('error', `本地模型加载失败：${error?.message || '请重新下载安装模型'}`);
    return null;
  }).finally(() => {
    loadingPromise = null;
  });
  return loadingPromise;
}

self.onmessage = async (event) => {
  const message = event.data || {};
  if (message.type === 'init') {
    createTranscriber().catch(() => {});
    return;
  }
  if (message.type === 'stop') {
    operationGeneration += 1;
    postStatus('stopped', '字幕识别已停止');
    return;
  }
  if (message.type === 'clear-cache') {
    operationGeneration += 1;
    await disposeTranscriber();
    self.postMessage({ type: 'cache-cleared' });
    return;
  }
  if (message.type !== 'transcribe' || !message.audio) return;

  const generation = operationGeneration;
  try {
    const model = await createTranscriber();
    if (!model || generation !== operationGeneration) return;
    postStatus('transcribing', '正在后台修正上一句…');
    const result = await model(new Float32Array(message.audio), {
      task: 'transcribe',
      language: message.language === 'en' ? 'en' : 'zh',
      chunk_length_s: 12,
      stride_length_s: 0.8,
      return_timestamps: false,
      do_sample: false,
      temperature: 0
    });
    if (generation !== operationGeneration) return;
    self.postMessage({
      type: 'transcript',
      text: String(result?.text || '').trim(),
      utteranceId: Number(message.utteranceId) || 0,
      primaryText: String(message.primaryText || '')
    });
    postStatus('ready', '整句校正完成');
  } catch (error) {
    postStatus('error', error?.message || '语音识别失败');
  } finally {
    self.postMessage({ type: 'idle' });
  }
};
