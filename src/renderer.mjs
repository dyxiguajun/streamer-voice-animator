import {
  DEFAULT_SETTINGS,
  avatarFilename,
  filterSensitiveWords,
  finalizeTranscript,
  formatCaptionForDisplay,
  hexToRgba,
  inputGainLinear,
  makeBlinkPlan,
  normalizeSettings,
  normalizeTranscriptCase,
  pickShakeOffset,
  randomBetween,
  sanitizeTranscript,
  shouldMouthBeOpen,
  shouldAcceptTranscriptCorrection,
  shouldWindowAcceptPointer,
  transcriptLanguage,
  validateSettings
} from './logic.mjs';

const api = window.streamerAPI || {
  async loadSettings() {
    return JSON.parse(localStorage.getItem('streamer-settings') || 'null');
  },
  async saveSettings(settings) {
    localStorage.setItem('streamer-settings', JSON.stringify(settings));
    return settings;
  },
  async loadSensitiveVocabulary() { return []; },
  async chooseBackground() {
    return null;
  },
  async getSpeechModelStatus() { return { state: 'idle', progress: 0 }; },
  async startSpeechModel() { return { state: 'error', detail: '浏览器预览不支持下载模型' }; },
  async pauseSpeechModel() { return { state: 'paused' }; },
  async stopSpeechModel() { return { state: 'stopped' }; },
  async deleteSpeechModel() { return { state: 'idle' }; },
  onSpeechModelUpdate() {},
  quit() {},
  minimize() {},
  toggleMaximize() {},
  setAlwaysOnTop() {},
  setIgnoreMouse() {},
  startDrag() {},
  moveDrag() {},
  endDrag() {},
  onPointerPosition() {},
  platform: 'browser'
};

const $ = (selector) => document.querySelector(selector);
const avatar = $('#avatar');
const stage = $('#stage');
const characterAnchor = $('#characterAnchor');
const characterShake = $('#characterShake');
const backgroundColorLayer = $('#backgroundColorLayer');
const backgroundImageLayer = $('#backgroundImageLayer');
const settingsDialog = $('#settingsDialog');
const settingsForm = $('#settingsForm');
const microphoneMenu = $('#microphoneMenu');
const microphoneLevel = $('#microphoneLevel');
const microphoneLevelOutput = $('#microphoneLevelOutput');
const thresholdMarker = $('#thresholdMarker');
const microphoneMessage = $('#microphoneMessage');
const validationMessage = $('#validationMessage');
const saveButton = $('#saveSettings');
const windowControls = $('#windowControls');
const speechBubble = $('#speechBubble');
const bubbleSurface = $('#bubbleSurface');
const speechBubbleText = $('#speechBubbleText');
const speechBubbleTextViewport = speechBubbleText.parentElement;
const speechStatus = $('#speechStatus');
const bubbleControls = $('#bubbleControls');
const bubbleAnchor = $('#bubbleAnchor');
const speechProgressBar = $('#speechProgressBar');
const speechProgressOutput = $('#speechProgressOutput');
const speechRoute = $('#speechRoute');
const previewBackgroundColor = $('#previewBackgroundColor');
const previewBackgroundImage = $('#previewBackgroundImage');
const previewCharacter = $('#previewCharacter');
const previewCharacterShake = $('#previewCharacterShake');
const previewAvatar = $('#previewAvatar');
const previewBubble = $('#previewBubble');
const previewBubbleText = $('#previewBubbleText');
const aboutDialog = $('#aboutDialog');

const numericFields = [
  'shakeStrength',
  'shakeStrengthY',
  'shakeFrequency',
  'blinkIntervalMin',
  'blinkIntervalMax',
  'blinkDurationMin',
  'blinkDurationMax',
  'doubleBlinkProbability',
  'doubleBlinkGapMin',
  'doubleBlinkGapMax'
];

let persisted = normalizeSettings();
let draft = normalizeSettings();
let eyesClosed = false;
let mouthOpen = false;
let shakeTimer = 0;
let blinkTimers = [];
let audioFrame = 0;
let audioContext = null;
let mediaStream = null;
let analyser = null;
let timeDomainData = null;
let currentAudioDevice = null;
let currentAudioDeviceLabel = '';
let mediaDeviceChangeTimer = 0;
let audioSource = null;
let inputGainNode = null;
let captionCaptureNode = null;
let captionSilentGain = null;
let captionCaptureSetupPromise = null;
let captionCaptureGeneration = 0;
let streamingCaptionWorker = null;
let correctionCaptionWorker = null;
let correctionWorkerBusy = false;
let correctionQueue = [];
let captionModelState = 'idle';
let streamingCaptionReady = false;
let captionUtteranceId = 0;
let captionDisplayedUtteranceId = -1;
let captionVoiceActive = false;
let captionRecognitionPending = false;
let captionStreamOpen = false;
let captionSkipPreRollForUtterance = 0;
let captionAudioByUtterance = new Map();
let captionPreRollChunks = [];
let captionPreRollSampleCount = 0;
let captionHistory = [];
let captionAnimationFrame = 0;
let captionTextAnimation = null;
let captionHideTimer = 0;
let captionBubbleVisible = false;
let lastCaptionUpdateMilliseconds = Number.NEGATIVE_INFINITY;
let lastSpeechActivityMilliseconds = Number.NEGATIVE_INFINITY;
let lastAboveThresholdMilliseconds = Number.NaN;
let lastAudioSampleMilliseconds = Number.NEGATIVE_INFINITY;
let ambientNoiseFloor = 0.4;
const captionDiagnostics = {
  capturedChunks: 0,
  streamedChunks: 0,
  voiceChunks: 0,
  partials: 0,
  finals: 0,
  corrections: 0,
  correctionsAccepted: 0,
  lastCorrection: '',
  worker: null
};
globalThis.__svaCaptionDiagnostics = captionDiagnostics;
let windowControlsTimer = 0;
let windowControlsVisible = false;
let lastPointer = { x: -1, y: -1 };
let mouseIgnored = false;
let dragCandidate = null;
let bubbleDrag = null;
let bubbleAnchorTimer = 0;
let suppressAvatarClick = false;
let sensitiveVocabulary = [];

function deepCopy(value) {
  return JSON.parse(JSON.stringify(value));
}

function setRangeProgress(input) {
  const minimum = Number(input.min) || 0;
  const maximum = Number(input.max) || 100;
  const progress = ((Number(input.value) - minimum) / (maximum - minimum)) * 100;
  input.style.setProperty('--range-progress', `${progress}%`);
}

function setAvatarImage() {
  const filename = avatarFilename(eyesClosed, mouthOpen);
  const nextUrl = new URL(`../input/${filename}`, import.meta.url).href;
  if (avatar.src !== nextUrl) avatar.src = nextUrl;
  if (previewAvatar?.src !== nextUrl) previewAvatar.src = nextUrl;
}

function setMouth(open) {
  if (mouthOpen === open) return;
  mouthOpen = open;
  setAvatarImage();
  resetShakeLoop();
}

function setEyes(closed) {
  if (eyesClosed === closed) return;
  eyesClosed = closed;
  setAvatarImage();
}

function clearBlinkTimers() {
  for (const timer of blinkTimers) window.clearTimeout(timer);
  blinkTimers = [];
}

function addBlinkTimer(callback, seconds) {
  const timer = window.setTimeout(() => {
    blinkTimers = blinkTimers.filter((item) => item !== timer);
    callback();
  }, Math.max(0, seconds * 1000));
  blinkTimers.push(timer);
  return timer;
}

function scheduleNextBlink() {
  const seconds = randomBetween(draft.blinkIntervalMin, draft.blinkIntervalMax);
  addBlinkTimer(runBlink, seconds);
}

function runBlink() {
  const plan = makeBlinkPlan(draft);
  setEyes(true);
  addBlinkTimer(() => {
    setEyes(false);
    if (!plan.doubleBlink) {
      scheduleNextBlink();
      return;
    }
    addBlinkTimer(() => {
      setEyes(true);
      addBlinkTimer(() => {
        setEyes(false);
        scheduleNextBlink();
      }, plan.secondClosedSeconds);
    }, plan.gapSeconds);
  }, plan.firstClosedSeconds);
}

function resetBlinkSchedule() {
  clearBlinkTimers();
  setEyes(false);
  scheduleNextBlink();
}

function resetShakeLoop() {
  window.clearTimeout(shakeTimer);
  shakeTimer = 0;
  const strength = Number(draft.shakeStrength);
  const strengthY = Number(draft.shakeStrengthY);
  const frequency = Number(draft.shakeFrequency);
  const duration = draft.shakeEasing === 'none' ? 0 : Math.max(16, (1000 / frequency) * 0.82);
  characterShake.style.setProperty('--shake-duration', `${duration.toFixed(0)}ms`);
  characterShake.style.setProperty('--shake-easing', draft.shakeEasing === 'none' ? 'linear' : draft.shakeEasing);
  previewCharacterShake?.style.setProperty('--shake-duration', `${duration.toFixed(0)}ms`);
  previewCharacterShake?.style.setProperty('--shake-easing', draft.shakeEasing === 'none' ? 'linear' : draft.shakeEasing);
  if (!mouthOpen || !Number.isFinite(strength) || !Number.isFinite(strengthY) || !Number.isFinite(frequency) || (strength <= 0 && strengthY <= 0) || frequency <= 0) {
    characterShake.style.setProperty('--shake-x', '0px');
    characterShake.style.setProperty('--shake-y', '0px');
    previewCharacterShake?.style.setProperty('--preview-shake-x', '0px');
    previewCharacterShake?.style.setProperty('--preview-shake-y', '0px');
    return;
  }

  const tick = () => {
    if (!mouthOpen) {
      characterShake.style.setProperty('--shake-x', '0px');
      characterShake.style.setProperty('--shake-y', '0px');
      previewCharacterShake?.style.setProperty('--preview-shake-x', '0px');
      previewCharacterShake?.style.setProperty('--preview-shake-y', '0px');
      return;
    }
    const offsetX = pickShakeOffset(strength);
    const offsetY = pickShakeOffset(strengthY);
    characterShake.style.setProperty('--shake-x', `${offsetX.toFixed(2)}px`);
    characterShake.style.setProperty('--shake-y', `${offsetY.toFixed(2)}px`);
    previewCharacterShake?.style.setProperty('--preview-shake-x', `${(offsetX * 0.38).toFixed(2)}px`);
    previewCharacterShake?.style.setProperty('--preview-shake-y', `${(offsetY * 0.38).toFixed(2)}px`);
    shakeTimer = window.setTimeout(tick, 1000 / frequency);
  };
  tick();
}

function escapeCssUrl(url) {
  return String(url || '').replace(/["\\\n\r]/g, (character) => `\\${character}`);
}

function updateBackgroundLayers(settings) {
  const imageUrl = settings.pendingBackgroundUrl || settings.backgroundImageUrl;
  if (settings.backgroundType === 'image' && imageUrl) {
    backgroundImageLayer.style.backgroundImage = `url("${escapeCssUrl(imageUrl)}")`;
    backgroundImageLayer.style.opacity = '1';
    backgroundColorLayer.style.opacity = '0';
    return;
  }
  backgroundImageLayer.style.opacity = '0';
  if (settings.backgroundType === 'transparent') {
    backgroundColorLayer.style.opacity = windowControlsVisible ? '0.3' : '0';
  } else {
    backgroundColorLayer.style.opacity = '1';
  }
}

function setMouseIgnored(ignored) {
  if (mouseIgnored === ignored) return;
  mouseIgnored = ignored;
  api.setIgnoreMouse(ignored);
}

function updatePointerAcceptance(point = lastPointer) {
  const rectangle = avatar.getBoundingClientRect();
  const bubbleRectangle = speechBubble.hidden ? null : speechBubble.getBoundingClientRect();
  const acceptsPointer = shouldWindowAcceptPointer({
    backgroundType: draft.backgroundType,
    controlsVisible: windowControlsVisible,
    dialogOpen: settingsDialog.open,
    point,
    avatarRectangle: rectangle,
    bubbleEnabled: draft.bubbleEnabled,
    bubbleLocked: draft.bubblePositionLocked,
    bubbleRectangle
  });
  setMouseIgnored(!acceptsPointer);
}

function applyBubbleSettings(settings) {
  speechBubble.hidden = !settings.bubbleEnabled || !captionBubbleVisible;
  bubbleControls.classList.toggle('disabled', !settings.bubbleEnabled);
  speechBubble.classList.toggle('interactive', settings.bubbleEnabled && !settings.bubblePositionLocked);
  if (settings.bubblePositionLocked) speechBubble.classList.remove('anchor-visible');
  for (const shape of ['dialogue', 'thought', 'rectangle', 'ellipse', 'rounded', 'explosion', 'american']) {
    speechBubble.classList.toggle(`shape-${shape}`, settings.bubbleShape === shape);
  }
  speechBubble.style.setProperty('--bubble-stroke', hexToRgba(settings.bubbleStrokeColor, settings.bubbleStrokeOpacity));
  speechBubble.style.setProperty('--bubble-fill', hexToRgba(settings.bubbleBackgroundColor, settings.bubbleBackgroundOpacity));
  speechBubble.style.color = settings.bubbleTextColor;
  speechBubble.style.fontFamily = `"${String(settings.bubbleFontFamily).replace(/["\\]/g, '')}", system-ui, sans-serif`;
  speechBubble.style.fontSize = `${settings.bubbleFontSize}px`;
  speechBubble.style.setProperty('--bubble-x', `${settings.bubblePositionX}px`);
  speechBubble.style.setProperty('--bubble-y', `${settings.bubblePositionY}px`);
  speechBubble.style.setProperty('--bubble-z', String(settings.bubbleScaleZ / 100));
  speechBubble.style.setProperty('--bubble-mirror', settings.bubbleMirrored ? '-1' : '1');
  speechBubble.style.setProperty('--bubble-text-mirror', settings.bubbleMirrored ? '-1' : '1');
  speechBubble.style.setProperty('--bubble-animation-duration', `${settings.bubbleAnimationDuration * 1000}ms`);
  if (captionBubbleVisible && speechBubbleText.textContent) {
    const layout = measureCaptionLayout();
    speechBubble.style.width = `${layout.width}px`;
    speechBubble.style.height = `${layout.height}px`;
    bubbleSurface.style.transition = 'none';
    bubbleSurface.style.width = `${layout.width}px`;
    bubbleSurface.style.height = `${layout.height}px`;
    bubbleSurface.getBoundingClientRect();
    bubbleSurface.style.transition = '';
  }
}

function applySettingsPreview(settings) {
  if (!previewCharacter) return;
  const imageUrl = settings.pendingBackgroundUrl || settings.backgroundImageUrl;
  previewBackgroundColor.style.background = settings.backgroundColor;
  previewBackgroundColor.style.opacity = settings.backgroundType === 'color' ? '1' : '0';
  previewBackgroundImage.style.backgroundImage = imageUrl ? `url("${escapeCssUrl(imageUrl)}")` : 'none';
  previewBackgroundImage.style.filter = `blur(${settings.backgroundBlur * 0.16}px)`;
  previewBackgroundImage.style.opacity = settings.backgroundType === 'image' && imageUrl ? '1' : '0';
  previewCharacter.style.setProperty('--preview-character-scale', String(settings.characterScale / 100));
  previewCharacterShake.style.setProperty('--character-mirror', settings.characterMirrored ? '-1' : '1');
  previewCharacterShake.classList.toggle('shadow-disabled', !settings.shadowEnabled);
  previewCharacterShake.style.setProperty('--shadow-opacity', String(settings.shadowOpacity / 100));
  previewCharacterShake.style.setProperty('--shadow-blur', `${(settings.shadowBlur * 0.14).toFixed(2)}px`);
  previewBubble.hidden = !settings.bubbleEnabled;
  for (const shape of ['dialogue', 'thought', 'rectangle', 'ellipse', 'rounded', 'explosion', 'american']) {
    previewBubble.classList.toggle(`shape-${shape}`, settings.bubbleShape === shape);
  }
  const ratioX = ($('#settingsPreview')?.clientWidth || 360) / Math.max(stage.clientWidth, 1);
  const ratioY = ($('#settingsPreview')?.clientHeight || 320) / Math.max(stage.clientHeight, 1);
  const previewScale = Math.min(ratioX, ratioY);
  const scaledPixels = (value) => `${(value * previewScale).toFixed(3)}px`;
  previewCharacter.style.width = scaledPixels(500);
  previewBubble.style.setProperty('--preview-bubble-x', `${settings.bubblePositionX * ratioX}px`);
  previewBubble.style.setProperty('--preview-bubble-y', `${settings.bubblePositionY * ratioY}px`);
  previewBubble.style.setProperty('--preview-bubble-min-width', scaledPixels(130));
  previewBubble.style.setProperty('--preview-bubble-max-width', scaledPixels(360));
  previewBubble.style.setProperty('--preview-bubble-min-height', scaledPixels(76));
  previewBubble.style.setProperty('--preview-bubble-max-height', scaledPixels(190));
  previewBubble.style.setProperty('--preview-bubble-padding-x', scaledPixels(25));
  previewBubble.style.setProperty('--preview-bubble-padding-y', scaledPixels(20));
  previewBubble.style.setProperty('--preview-bubble-border-width', scaledPixels(3));
  previewBubble.style.setProperty('--preview-tail-width', scaledPixels(36));
  previewBubble.style.setProperty('--preview-tail-height', scaledPixels(32));
  previewBubble.style.setProperty('--preview-tail-bottom', scaledPixels(-27));
  previewBubble.style.setProperty('--preview-thought-large-right', scaledPixels(24));
  previewBubble.style.setProperty('--preview-thought-large-bottom', scaledPixels(-26));
  previewBubble.style.setProperty('--preview-thought-large-size', scaledPixels(20));
  previewBubble.style.setProperty('--preview-thought-small-right', scaledPixels(8));
  previewBubble.style.setProperty('--preview-thought-small-bottom', scaledPixels(-42));
  previewBubble.style.setProperty('--preview-thought-small-size', scaledPixels(10));
  previewBubble.style.setProperty('--preview-ellipse-min-height', scaledPixels(112));
  previewBubble.style.setProperty('--preview-rounded-radius', scaledPixels(22));
  previewBubble.style.setProperty('--preview-explosion-padding-x', scaledPixels(34));
  previewBubble.style.setProperty('--preview-explosion-padding-y', scaledPixels(28));
  previewBubble.style.setProperty('--preview-explosion-inset', scaledPixels(4));
  previewBubble.style.setProperty('--preview-american-min-width', scaledPixels(240));
  previewBubble.style.setProperty('--preview-american-max-width', scaledPixels(440));
  previewBubble.style.setProperty('--preview-american-min-height', scaledPixels(72));
  previewBubble.style.setProperty('--preview-american-padding-x', scaledPixels(32));
  previewBubble.style.setProperty('--preview-american-padding-y', scaledPixels(15));
  previewBubble.style.setProperty('--bubble-z', String(settings.bubbleScaleZ / 100));
  previewBubble.style.setProperty('--bubble-mirror', settings.bubbleMirrored ? '-1' : '1');
  previewBubble.style.setProperty('--bubble-text-mirror', settings.bubbleMirrored ? '-1' : '1');
  previewBubble.style.setProperty('--bubble-animation-duration', `${settings.bubbleAnimationDuration * 1000}ms`);
  previewBubble.style.setProperty('--bubble-stroke', hexToRgba(settings.bubbleStrokeColor, settings.bubbleStrokeOpacity));
  previewBubble.style.setProperty('--bubble-fill', hexToRgba(settings.bubbleBackgroundColor, settings.bubbleBackgroundOpacity));
  previewBubble.style.color = settings.bubbleTextColor;
  previewBubble.style.fontFamily = `"${String(settings.bubbleFontFamily).replace(/["\\]/g, '')}", system-ui, sans-serif`;
  previewBubble.style.fontSize = scaledPixels(settings.bubbleFontSize);
  previewBubbleText.textContent = speechBubbleText.textContent;
}

function applyVisualSettings(settings) {
  characterAnchor.style.setProperty('--character-scale', String(settings.characterScale / 100));
  characterShake.style.setProperty('--character-mirror', settings.characterMirrored ? '-1' : '1');
  characterShake.classList.toggle('shadow-disabled', !settings.shadowEnabled);
  characterShake.style.setProperty('--shadow-opacity', String(settings.shadowOpacity / 100));
  characterShake.style.setProperty('--shadow-blur', `${(settings.shadowBlur * 0.4).toFixed(2)}px`);
  if (inputGainNode && audioContext) {
    inputGainNode.gain.setTargetAtTime(inputGainLinear(settings.inputGainDb), audioContext.currentTime, 0.018);
  }
  backgroundColorLayer.style.background = settings.backgroundColor;
  backgroundImageLayer.style.filter = `blur(${settings.backgroundBlur * 0.4}px)`;

  updateBackgroundLayers(settings);
  stage.dataset.backgroundType = settings.backgroundType;
  thresholdMarker.style.left = `${settings.talkThreshold}%`;
  api.setAlwaysOnTop(settings.alwaysOnTop);
  applyBubbleSettings(settings);
  applySettingsPreview(settings);
  updatePointerAcceptance();
  resetShakeLoop();
}

function formNumber(name) {
  const value = settingsForm.elements[name].value;
  return value === '' ? Number.NaN : Number(value);
}

function readFormIntoDraft() {
  const selectedBackground = settingsForm.querySelector('input[name="backgroundType"]:checked');
  draft.microphoneEnabled = $('#microphoneEnabled').checked;
  draft.inputGainDb = Number($('#inputGainDb').value);
  draft.talkThreshold = Number($('#talkThreshold').value);
  draft.mouthSmoothing = Number($('#mouthSmoothing').value);
  draft.characterScale = Number($('#characterScale').value);
  draft.characterMirrored = $('#characterMirrored').checked;
  draft.backgroundType = selectedBackground?.value || draft.backgroundType;
  draft.backgroundColor = $('#backgroundColor').value;
  draft.backgroundBlur = Number($('#backgroundBlur').value);
  draft.shadowEnabled = $('#shadowEnabled').checked;
  draft.shadowOpacity = Number($('#shadowOpacity').value);
  draft.shadowBlur = Number($('#shadowBlur').value);
  draft.alwaysOnTop = $('#alwaysOnTop').checked;
  draft.bubbleEnabled = $('#bubbleEnabled').checked;
  draft.bubbleShape = $('#bubbleShape').value;
  draft.bubbleStrokeColor = $('#bubbleStrokeColor').value;
  draft.bubbleStrokeOpacity = Number($('#bubbleStrokeOpacity').value);
  draft.bubbleBackgroundColor = $('#bubbleBackgroundColor').value;
  draft.bubbleBackgroundOpacity = Number($('#bubbleBackgroundOpacity').value);
  draft.bubbleTextColor = $('#bubbleTextColor').value;
  draft.bubbleFontFamily = $('#bubbleFontFamily').value;
  draft.bubbleFontSize = Number($('#bubbleFontSize').value);
  draft.bubblePositionX = Number($('#bubblePositionX').value);
  draft.bubblePositionY = Number($('#bubblePositionY').value);
  draft.bubbleScaleZ = Number($('#bubbleScaleZ').value);
  draft.bubbleMirrored = $('#bubbleMirrored').checked;
  draft.bubblePositionLocked = $('#bubblePositionLocked').checked;
  draft.bubbleAnimationDuration = Number($('#bubbleAnimationDuration').value);
  draft.shakeEasing = $('#shakeEasing').value;
  for (const name of numericFields) draft[name] = formNumber(name);
}

function showValidation() {
  const errors = validateSettings(draft);
  validationMessage.hidden = errors.length === 0;
  validationMessage.textContent = errors[0] || '';
  for (const name of numericFields) settingsForm.elements[name].classList.remove('invalid');
  if (errors.length) {
    for (const name of numericFields) {
      if (!Number.isFinite(Number(draft[name]))) settingsForm.elements[name].classList.add('invalid');
    }
  }
  return errors;
}

function updateOutputs() {
  const gain = Number(draft.inputGainDb);
  $('#inputGainDbOutput').textContent = `${gain > 0 ? '+' : ''}${Math.round(gain)} dB`;
  $('#talkThresholdOutput').textContent = `${Math.round(draft.talkThreshold)}%`;
  $('#mouthSmoothingOutput').textContent = `${Number(draft.mouthSmoothing).toFixed(2)} 秒`;
  $('#characterScaleOutput').textContent = `${Math.round(draft.characterScale)}%`;
  $('#backgroundBlurOutput').textContent = `${Math.round(draft.backgroundBlur)}%`;
  $('#shadowOpacityOutput').textContent = `${Math.round(draft.shadowOpacity)}%`;
  $('#shadowBlurOutput').textContent = `${Math.round(draft.shadowBlur)}%`;
  $('#bubbleStrokeOpacityOutput').textContent = `${Math.round(draft.bubbleStrokeOpacity)}%`;
  $('#bubbleBackgroundOpacityOutput').textContent = `${Math.round(draft.bubbleBackgroundOpacity)}%`;
  $('#bubbleFontSizeOutput').textContent = `${Math.round(draft.bubbleFontSize)} px`;
  $('#bubblePositionXOutput').textContent = `${Math.round(draft.bubblePositionX)} px`;
  $('#bubblePositionYOutput').textContent = `${Math.round(draft.bubblePositionY)} px`;
  $('#bubbleScaleZOutput').textContent = `${Math.round(draft.bubbleScaleZ)}%`;
  $('#bubbleAnimationDurationOutput').textContent = `${Number(draft.bubbleAnimationDuration).toFixed(2)} 秒`;
  $('#backgroundColorValue').textContent = draft.backgroundColor.toUpperCase();
  thresholdMarker.style.left = `${draft.talkThreshold}%`;
  for (const input of settingsForm.querySelectorAll('input[type="range"]')) setRangeProgress(input);
}

function updateBackgroundControls() {
  $('#colorControls').hidden = draft.backgroundType !== 'color';
  $('#imageControls').hidden = draft.backgroundType !== 'image';
  const name = draft.pendingBackgroundName || draft.backgroundImageName || '尚未选择图片';
  $('#backgroundImageName').textContent = name;
  bubbleControls.classList.toggle('disabled', !draft.bubbleEnabled);
  $('#shadowControls').hidden = !draft.shadowEnabled;
}

function ensureFontOption(fontFamily) {
  const select = $('#bubbleFontFamily');
  if ([...select.options].some((option) => option.value === fontFamily)) return;
  const option = document.createElement('option');
  option.value = fontFamily;
  option.textContent = fontFamily;
  select.append(option);
}

function populateForm(settings) {
  $('#microphoneEnabled').checked = settings.microphoneEnabled;
  $('#inputGainDb').value = settings.inputGainDb;
  $('#talkThreshold').value = settings.talkThreshold;
  $('#mouthSmoothing').value = settings.mouthSmoothing;
  $('#characterScale').value = settings.characterScale;
  $('#characterMirrored').checked = settings.characterMirrored;
  $('#backgroundColor').value = settings.backgroundColor;
  $('#backgroundBlur').value = settings.backgroundBlur;
  $('#shadowEnabled').checked = settings.shadowEnabled;
  $('#shadowOpacity').value = settings.shadowOpacity;
  $('#shadowBlur').value = settings.shadowBlur;
  $('#alwaysOnTop').checked = settings.alwaysOnTop;
  $('#bubbleEnabled').checked = settings.bubbleEnabled;
  $('#bubbleShape').value = settings.bubbleShape;
  $('#bubbleStrokeColor').value = settings.bubbleStrokeColor;
  $('#bubbleStrokeOpacity').value = settings.bubbleStrokeOpacity;
  $('#bubbleBackgroundColor').value = settings.bubbleBackgroundColor;
  $('#bubbleBackgroundOpacity').value = settings.bubbleBackgroundOpacity;
  $('#bubbleTextColor').value = settings.bubbleTextColor;
  ensureFontOption(settings.bubbleFontFamily);
  $('#bubbleFontFamily').value = settings.bubbleFontFamily;
  $('#bubbleFontSize').value = settings.bubbleFontSize;
  $('#bubblePositionX').value = settings.bubblePositionX;
  $('#bubblePositionY').value = settings.bubblePositionY;
  $('#bubbleScaleZ').value = settings.bubbleScaleZ;
  $('#bubbleMirrored').checked = settings.bubbleMirrored;
  $('#bubblePositionLocked').checked = settings.bubblePositionLocked;
  $('#bubbleAnimationDuration').value = settings.bubbleAnimationDuration;
  $('#shakeEasing').value = settings.shakeEasing;
  for (const radio of settingsForm.querySelectorAll('input[name="backgroundType"]')) {
    radio.checked = radio.value === settings.backgroundType;
  }
  for (const name of numericFields) settingsForm.elements[name].value = settings[name];
  $('#microphonePicker').textContent = settings.microphoneDeviceLabel || '选择输入设备';
  $('#microphonePicker').disabled = !settings.microphoneEnabled;
  updateOutputs();
  updateBackgroundControls();
  showValidation();
}

function showMicrophoneMessage(message = '') {
  microphoneMessage.textContent = message;
  microphoneMessage.hidden = !message;
}

function setSpeechStatus(message) {
  speechStatus.textContent = message;
}

function updateSpeechProgress(value = 0, route = '') {
  const safeValue = Math.max(0, Math.min(100, Number(value) || 0));
  speechProgressBar.style.width = `${safeValue}%`;
  speechProgressOutput.textContent = `${Math.round(safeValue)}%`;
  if (route) speechRoute.textContent = route;
}

function setCaptionModelState(state, detail = '') {
  captionModelState = state;
  if (detail) setSpeechStatus(detail);
  $('#pauseSpeechModel').disabled = state !== 'loading';
  $('#stopSpeechModel').disabled = state !== 'loading';
  $('#prepareSpeechModel').disabled = ['loading', 'ready', 'initializing', 'recognizing'].includes(state);
  $('#prepareSpeechModel').textContent = state === 'paused' ? '继续下载' : '准备 / 继续';
  $('#uninstallSpeechModel').hidden = !['ready', 'initializing', 'recognizing'].includes(state);
}

function handleSpeechModelUpdate(update = {}) {
  const state = update.state || 'idle';
  setCaptionModelState(state, update.detail || '字幕模型尚未准备');
  updateSpeechProgress(update.progress || 0, update.route || (state === 'ready' ? '本机缓存' : '等待下载'));
  if (state === 'ready' && draft.bubbleEnabled) ensureStreamingCaptionWorker().postMessage({ type: 'init' });
}

async function prepareSpeechModel() {
  setCaptionModelState('loading', '正在连接语音模型下载链路…');
  handleSpeechModelUpdate(await api.startSpeechModel());
}

function captionTextForPhase(rawText, phase) {
  const finalPhase = phase === 'final' || phase === 'correcting' || phase === 'correction';
  const clean = filterSensitiveWords(
    normalizeTranscriptCase(sanitizeTranscript(rawText), { final: finalPhase }),
    sensitiveVocabulary
  );
  const showActivity = phase === 'partial' && captionVoiceActive && captionRecognitionPending;
  if (!clean) return showActivity ? '…' : '';
  const formatted = filterSensitiveWords(
    formatCaptionForDisplay(clean, { final: finalPhase }),
    sensitiveVocabulary
  );
  if (!formatted) return showActivity ? '…' : '';
  return showActivity ? `${formatted.replace(/…+$/gu, '')}…` : formatted.replace(/…+$/gu, '');
}

function setCaptionBubbleVisible(visible) {
  captionBubbleVisible = Boolean(visible);
  speechBubble.hidden = !draft.bubbleEnabled || !captionBubbleVisible;
  updatePointerAcceptance();
}

function cancelCaptionHide() {
  window.clearTimeout(captionHideTimer);
  captionHideTimer = 0;
}

function scheduleCaptionHide() {
  cancelCaptionHide();
  captionHideTimer = window.setTimeout(() => {
    if (captionVoiceActive || captionRecognitionPending) return;
    captionTextAnimation?.cancel();
    captionTextAnimation = null;
    setCaptionBubbleVisible(false);
  }, 10_000);
}

function setCaptionTextImmediate(text, { show = Boolean(text) } = {}) {
  speechBubbleText.textContent = text;
  previewBubbleText.textContent = text;
  if (show) {
    if (captionVoiceActive || captionRecognitionPending) cancelCaptionHide();
    setCaptionBubbleVisible(true);
    fitCaptionBubbleImmediately();
  }
}

function beginCaptionUtterance({ usePreRoll = true } = {}) {
  if (!streamingCaptionReady || !streamingCaptionWorker) return false;
  captionUtteranceId += 1;
  captionStreamOpen = true;
  captionRecognitionPending = true;
  captionSkipPreRollForUtterance = usePreRoll ? 0 : captionUtteranceId;
  setCaptionTextImmediate('…');
  return true;
}

function syncCaptionActivityIndicator() {
  const current = speechBubbleText.textContent || '';
  const withoutIndicator = current.replace(/…+$/gu, '');
  const next = captionVoiceActive && captionRecognitionPending ? `${withoutIndicator}…` : withoutIndicator;
  if (next !== current) setCaptionTextImmediate(next, { show: Boolean(next) });
  if (captionVoiceActive && captionRecognitionPending) {
    cancelCaptionHide();
    setCaptionBubbleVisible(true);
  } else if (next) {
    scheduleCaptionHide();
  } else {
    cancelCaptionHide();
    setCaptionBubbleVisible(false);
  }
}

function measureCaptionLayout() {
  const bubbleStyle = getComputedStyle(speechBubble);
  const minimumBubbleWidth = Number.parseFloat(bubbleStyle.minWidth) || 130;
  const maximumBubbleWidth = Number.parseFloat(bubbleStyle.maxWidth) || Math.min(360, window.innerWidth * 0.42);
  const minimumBubbleHeight = Number.parseFloat(bubbleStyle.minHeight) || 76;
  const maximumBubbleHeight = Number.parseFloat(bubbleStyle.maxHeight) || 190;
  const horizontalChrome = (Number.parseFloat(bubbleStyle.paddingLeft) || 0)
    + (Number.parseFloat(bubbleStyle.paddingRight) || 0);
  const verticalChrome = (Number.parseFloat(bubbleStyle.paddingTop) || 0)
    + (Number.parseFloat(bubbleStyle.paddingBottom) || 0);
  speechBubbleTextViewport.style.inset = `${bubbleStyle.paddingTop} ${bubbleStyle.paddingRight} ${bubbleStyle.paddingBottom} ${bubbleStyle.paddingLeft}`;
  const maximumTextWidth = Math.max(1, maximumBubbleWidth - horizontalChrome);
  const lineHeight = Number.parseFloat(bubbleStyle.lineHeight)
    || (Number.parseFloat(bubbleStyle.fontSize) || 24) * 1.35;
  const maximumTextHeight = Math.max(lineHeight, maximumBubbleHeight - verticalChrome);
  speechBubbleText.style.webkitLineClamp = String(Math.max(1, Math.min(5,
    Math.floor(maximumTextHeight / Math.max(1, lineHeight)))));
  speechBubbleText.style.width = 'max-content';
  speechBubbleText.style.maxWidth = `${maximumTextWidth}px`;
  const naturalTextWidth = Math.ceil(speechBubbleText.offsetWidth);
  const width = Math.max(minimumBubbleWidth,
    Math.min(maximumBubbleWidth, naturalTextWidth + horizontalChrome));
  const textWidth = Math.max(1, width - horizontalChrome);
  speechBubbleText.style.width = `${textWidth}px`;
  speechBubbleText.style.maxWidth = '';
  const height = Math.max(minimumBubbleHeight,
    Math.min(maximumBubbleHeight, Math.ceil(speechBubbleText.offsetHeight) + verticalChrome));
  return { width, height };
}

function fitCaptionBubbleImmediately() {
  if (!captionBubbleVisible || !speechBubbleText.textContent) return;
  const layout = measureCaptionLayout();
  window.cancelAnimationFrame(captionAnimationFrame);
  speechBubble.style.width = `${layout.width}px`;
  speechBubble.style.height = `${layout.height}px`;
  bubbleSurface.style.transition = 'none';
  bubbleSurface.style.width = `${layout.width}px`;
  bubbleSurface.style.height = `${layout.height}px`;
  bubbleSurface.getBoundingClientRect();
  bubbleSurface.style.transition = '';
}

function animateCaptionSentence(rawText, utteranceId, phase = 'partial') {
  const next = captionTextForPhase(rawText, phase);
  if (!next) return;
  const previousUtteranceId = captionDisplayedUtteranceId;
  const wasVisible = captionBubbleVisible;
  const firstFrameOfUtterance = previousUtteranceId !== utteranceId;
  captionDisplayedUtteranceId = utteranceId;
  setCaptionBubbleVisible(true);
  if (phase === 'partial') cancelCaptionHide();
  else scheduleCaptionHide();
  const configuredDuration = Math.max(50, Number(draft.bubbleAnimationDuration) * 1000);
  const elapsed = performance.now() - lastCaptionUpdateMilliseconds;
  const duration = elapsed < configuredDuration ? Math.max(70, elapsed * 0.72) : configuredDuration;
  lastCaptionUpdateMilliseconds = performance.now();
  speechBubble.style.setProperty('--bubble-animation-duration', `${duration}ms`);
  previewBubble.style.setProperty('--bubble-animation-duration', `${duration}ms`);
  const surfaceStyle = getComputedStyle(bubbleSurface);
  const oldWidth = Number.parseFloat(surfaceStyle.width) || speechBubble.offsetWidth;
  const oldHeight = Number.parseFloat(surfaceStyle.height) || speechBubble.offsetHeight;
  speechBubbleText.textContent = next;
  previewBubbleText.textContent = next;
  const layout = measureCaptionLayout();
  const newWidth = layout.width;
  const newHeight = layout.height;
  speechBubble.style.width = `${newWidth}px`;
  speechBubble.style.height = `${newHeight}px`;
  bubbleSurface.style.transition = 'none';
  bubbleSurface.style.width = `${oldWidth}px`;
  bubbleSurface.style.height = `${oldHeight}px`;
  bubbleSurface.getBoundingClientRect();
  bubbleSurface.style.transition = '';
  window.cancelAnimationFrame(captionAnimationFrame);
  captionAnimationFrame = window.requestAnimationFrame(() => {
    bubbleSurface.style.width = `${newWidth}px`;
    bubbleSurface.style.height = `${newHeight}px`;
  });
  captionTextAnimation?.cancel();
  captionTextAnimation = null;
  speechBubbleText.style.opacity = '1';
  if (!wasVisible || firstFrameOfUtterance) {
    const textDuration = Math.max(80, Math.min(240, configuredDuration * 0.72));
    captionTextAnimation = speechBubbleText.animate([
      { opacity: 0.22 },
      { opacity: 1 }
    ], {
      duration: textDuration,
      easing: 'cubic-bezier(.16, 1, .3, 1)'
    });
  }
  window.setTimeout(() => {
    if (speechBubbleText.textContent !== next) return;
    bubbleSurface.style.width = '';
    bubbleSurface.style.height = '';
    speechBubble.style.setProperty('--bubble-animation-duration', `${configuredDuration}ms`);
    previewBubble.style.setProperty('--bubble-animation-duration', `${configuredDuration}ms`);
  }, duration + 40);
}

function rememberCaptionHistory(record) {
  captionHistory = captionHistory.filter((item) => item.utteranceId !== record.utteranceId);
  captionHistory.push(record);
  captionHistory = captionHistory.slice(-3);
}

function mergeCapturedAudio(capture) {
  const total = capture?.sampleCount || 0;
  if (!total) return null;
  const merged = new Float32Array(total);
  let offset = 0;
  for (const chunk of capture.chunks) {
    merged.set(chunk, offset);
    offset += chunk.length;
  }
  return downsampleAudio(merged, capture.sampleRate);
}

function processCorrectionQueue() {
  if (correctionWorkerBusy || correctionQueue.length === 0) return;
  const job = correctionQueue.shift();
  correctionWorkerBusy = true;
  ensureCorrectionCaptionWorker().postMessage({
    type: 'transcribe',
    audio: job.audio.buffer,
    utteranceId: job.utteranceId,
    primaryText: job.primaryText,
    language: transcriptLanguage(job.primaryText)
  }, [job.audio.buffer]);
}

function queueCaptionCorrection(utteranceId, primaryText) {
  const capture = captionAudioByUtterance.get(utteranceId);
  captionAudioByUtterance.delete(utteranceId);
  if (!capture || capture.sampleCount < capture.sampleRate * 0.32) return false;
  const audio = mergeCapturedAudio(capture);
  if (!audio?.length) return false;
  let sumSquares = 0;
  let peak = 0;
  for (const sample of audio) {
    sumSquares += sample * sample;
    peak = Math.max(peak, Math.abs(sample));
  }
  if (peak < 0.008 || Math.sqrt(sumSquares / audio.length) < 0.0015) return false;
  correctionQueue.push({ utteranceId, primaryText, audio });
  correctionQueue = correctionQueue.slice(-3);
  processCorrectionQueue();
  return true;
}

function finalizeStreamingCaption(rawText, utteranceId) {
  const primaryText = sanitizeTranscript(rawText);
  if (!primaryText) return;
  captionStreamOpen = false;
  captionRecognitionPending = false;
  const record = {
    utteranceId,
    primaryText,
    finalText: finalizeTranscript(primaryText)
  };
  rememberCaptionHistory(record);
  const correcting = queueCaptionCorrection(utteranceId, primaryText);
  animateCaptionSentence(primaryText, utteranceId, correcting ? 'correcting' : 'final');
  if (!correcting && streamingCaptionReady) {
    setCaptionModelState('ready', '中英 Paraformer 流式字幕已就绪 · 普通话优先');
  }
}

function applyCaptionCorrection(message) {
  const utteranceId = Number(message.utteranceId) || 0;
  const record = captionHistory.find((item) => item.utteranceId === utteranceId);
  if (!record) return;
  const corrected = sanitizeTranscript(message.text);
  captionDiagnostics.corrections += 1;
  captionDiagnostics.lastCorrection = corrected;
  if (shouldAcceptTranscriptCorrection(record.primaryText, corrected)) {
    record.finalText = finalizeTranscript(corrected);
    captionDiagnostics.correctionsAccepted += 1;
  }
  if (captionDisplayedUtteranceId === utteranceId) {
    if (!captionBubbleVisible) return;
    animateCaptionSentence(record.finalText, utteranceId, 'correction');
  }
}

function ensureStreamingCaptionWorker() {
  if (streamingCaptionWorker) return streamingCaptionWorker;
  streamingCaptionReady = false;
  streamingCaptionWorker = new Worker(new URL('./streaming-speech-worker.js', import.meta.url));
  streamingCaptionWorker.addEventListener('message', (event) => {
    const message = event.data || {};
    if (message.type === 'status') {
      const state = message.status || 'idle';
      streamingCaptionReady = state === 'ready';
      setCaptionModelState(state, message.detail || '本地流式字幕运行中');
      if (state === 'ready' || state === 'recognizing') {
        updateSpeechProgress(100, '本机缓存 · Paraformer 中英流式识别 + Whisper base 整句校正');
      }
      if (state === 'ready') syncCaptionActivityIndicator();
      return;
    }
    if (message.type === 'partial') {
      captionDiagnostics.partials += 1;
      const text = sanitizeTranscript(message.text);
      if (!text) return;
      captionRecognitionPending = true;
      setCaptionModelState('recognizing', '正在流式识别…');
      animateCaptionSentence(text, Number(message.utteranceId) || 0, 'partial');
      return;
    }
    if (message.type === 'final') {
      captionDiagnostics.finals += 1;
      finalizeStreamingCaption(message.text, Number(message.utteranceId) || 0);
      return;
    }
    if (message.type === 'idle') {
      const continueListening = Boolean(message.continueListening)
        && captionVoiceActive
        && streamingCaptionReady;
      captionStreamOpen = false;
      captionRecognitionPending = false;
      syncCaptionActivityIndicator();
      if (streamingCaptionReady) setCaptionModelState('ready', '中英 Paraformer 流式字幕已就绪 · 普通话优先');
      if (continueListening) beginCaptionUtterance({ usePreRoll: false });
      return;
    }
    if (message.type === 'diagnostic') captionDiagnostics.worker = message;
  });
  streamingCaptionWorker.addEventListener('error', (event) => {
    streamingCaptionReady = false;
    captionStreamOpen = false;
    captionRecognitionPending = false;
    syncCaptionActivityIndicator();
    setCaptionModelState('error', `流式字幕引擎错误：${event.message || '无法启动'}`);
  });
  return streamingCaptionWorker;
}

function ensureCorrectionCaptionWorker() {
  if (correctionCaptionWorker) return correctionCaptionWorker;
  correctionCaptionWorker = new Worker(new URL('./speech-worker.mjs', import.meta.url), { type: 'module' });
  correctionCaptionWorker.addEventListener('message', (event) => {
    const message = event.data || {};
    if (message.type === 'status') {
      if (message.status === 'loading') setSpeechStatus('正在首次加载整句校正器；流式出字不受影响…');
      else if (message.status === 'transcribing') setSpeechStatus('正在后台修正上一句…');
      else if (message.status === 'error') setSpeechStatus(message.detail || '整句校正器暂时不可用');
      return;
    }
    if (message.type === 'transcript') {
      applyCaptionCorrection(message);
      return;
    }
    if (message.type === 'idle') {
      correctionWorkerBusy = false;
      if (streamingCaptionReady && !captionVoiceActive) {
        setCaptionModelState('ready', '中英 Paraformer 流式字幕已就绪 · 普通话优先');
      }
      processCorrectionQueue();
    }
  });
  correctionCaptionWorker.addEventListener('error', (event) => {
    correctionWorkerBusy = false;
    setSpeechStatus(`整句校正器错误：${event.message || '流式字幕仍可继续使用'}`);
    processCorrectionQueue();
  });
  return correctionCaptionWorker;
}

function disposeCaptionWorkers() {
  streamingCaptionWorker?.terminate();
  correctionCaptionWorker?.terminate();
  streamingCaptionWorker = null;
  correctionCaptionWorker = null;
  streamingCaptionReady = false;
  correctionWorkerBusy = false;
  captionStreamOpen = false;
  captionRecognitionPending = false;
  captionSkipPreRollForUtterance = 0;
  correctionQueue = [];
  cancelCaptionHide();
  setCaptionBubbleVisible(false);
}

function downsampleAudio(input, inputRate, outputRate = 16000) {
  if (inputRate === outputRate) return input;
  const ratio = inputRate / outputRate;
  const output = new Float32Array(Math.floor(input.length / ratio));
  for (let outputIndex = 0; outputIndex < output.length; outputIndex += 1) {
    const start = Math.floor(outputIndex * ratio);
    const end = Math.max(start + 1, Math.floor((outputIndex + 1) * ratio));
    let sum = 0;
    for (let inputIndex = start; inputIndex < end && inputIndex < input.length; inputIndex += 1) sum += input[inputIndex];
    output[outputIndex] = sum / Math.max(1, end - start);
  }
  return output;
}

function setupCaptionCapture() {
  if (!draft.bubbleEnabled || !audioContext || !audioSource || captionCaptureNode) return Promise.resolve();
  if (captionCaptureSetupPromise) return captionCaptureSetupPromise;
  const setupGeneration = captionCaptureGeneration;
  const setupContext = audioContext;
  const setupSource = inputGainNode || audioSource;
  const setupPromise = (async () => {
    try {
      await setupContext.audioWorklet.addModule(new URL('./audio-capture-worklet.js', import.meta.url));
      if (setupGeneration !== captionCaptureGeneration
        || setupContext !== audioContext
        || captionCaptureNode
        || !draft.bubbleEnabled) return;
    captionCaptureNode = new AudioWorkletNode(audioContext, 'caption-capture');
    captionSilentGain = audioContext.createGain();
    captionSilentGain.gain.value = 0;
    captionCaptureNode.port.onmessage = (event) => {
      const chunk = event.data;
      if (!(chunk instanceof Float32Array)) return;
      captionDiagnostics.capturedChunks += 1;
      const workerReady = streamingCaptionReady && streamingCaptionWorker;
      if (captionStreamOpen && captionUtteranceId > 0) {
        let capture = captionAudioByUtterance.get(captionUtteranceId);
        if (!capture) {
          const includePreRoll = captionSkipPreRollForUtterance !== captionUtteranceId;
          capture = {
            chunks: includePreRoll ? captionPreRollChunks.map((item) => item.slice()) : [],
            sampleCount: includePreRoll ? captionPreRollSampleCount : 0,
            sampleRate: audioContext.sampleRate
          };
          captionAudioByUtterance.set(captionUtteranceId, capture);
          if (workerReady && includePreRoll) {
            for (const preRoll of captionPreRollChunks) {
              const preRollAudio = downsampleAudio(preRoll, audioContext.sampleRate);
              streamingCaptionWorker.postMessage({
                type: 'audio', audio: preRollAudio.buffer, voiceActive: true, utteranceId: captionUtteranceId
              }, [preRollAudio.buffer]);
            }
          }
          if (!includePreRoll) captionSkipPreRollForUtterance = 0;
        }
        capture.chunks.push(chunk.slice());
        capture.sampleCount += chunk.length;
        const maximumSamples = capture.sampleRate * 8;
        while (capture.sampleCount > maximumSamples && capture.chunks.length > 1) {
          capture.sampleCount -= capture.chunks.shift().length;
        }
        while (captionAudioByUtterance.size > 3) {
          captionAudioByUtterance.delete(captionAudioByUtterance.keys().next().value);
        }
      }
      if (workerReady) {
        captionDiagnostics.streamedChunks += 1;
        if (captionVoiceActive) captionDiagnostics.voiceChunks += 1;
        const streamingAudio = downsampleAudio(chunk, audioContext.sampleRate);
        streamingCaptionWorker.postMessage({
          type: 'audio',
          audio: streamingAudio.buffer,
          voiceActive: captionVoiceActive,
          utteranceId: captionUtteranceId
        }, [streamingAudio.buffer]);
      }
      captionPreRollChunks.push(chunk.slice());
      captionPreRollSampleCount += chunk.length;
      // Keep enough audio before the level gate opens to preserve quiet initial
      // consonants and short English words such as “hi”.
      const maximumPreRollSamples = audioContext.sampleRate * 0.55;
      while (captionPreRollSampleCount > maximumPreRollSamples && captionPreRollChunks.length > 1) {
        captionPreRollSampleCount -= captionPreRollChunks.shift().length;
      }
    };
    setupSource.connect(captionCaptureNode);
    captionCaptureNode.connect(captionSilentGain);
    captionSilentGain.connect(audioContext.destination);
    } catch (error) {
      if (setupGeneration === captionCaptureGeneration) {
        setSpeechStatus(`无法读取字幕音频：${error?.message || '未知错误'}`);
      }
    }
  })();
  captionCaptureSetupPromise = setupPromise;
  setupPromise.finally(() => {
    if (captionCaptureSetupPromise === setupPromise) captionCaptureSetupPromise = null;
  });
  return setupPromise;
}

function teardownCaptionCapture() {
  captionCaptureGeneration += 1;
  captionCaptureSetupPromise = null;
  const captureNode = captionCaptureNode;
  const silentGain = captionSilentGain;
  captionCaptureNode = null;
  captionSilentGain = null;
  if (captureNode) captureNode.port.onmessage = null;
  try { captureNode?.disconnect(); } catch {}
  try { silentGain?.disconnect(); } catch {}
  captionVoiceActive = false;
  captionStreamOpen = false;
  captionRecognitionPending = false;
  captionSkipPreRollForUtterance = 0;
  syncCaptionActivityIndicator();
  captionAudioByUtterance.clear();
  captionPreRollChunks = [];
  captionPreRollSampleCount = 0;
}

function startCaptioning() {
  if (!draft.bubbleEnabled) return;
  if (!draft.microphoneEnabled) {
    setSpeechStatus('请先启用输入，字幕会自动开始。');
    return;
  }
  if (['ready', 'recognizing'].includes(captionModelState)) {
    ensureStreamingCaptionWorker().postMessage({ type: 'init' });
  } else if (!['loading', 'initializing'].includes(captionModelState)) {
    prepareSpeechModel();
  }
  setupCaptionCapture();
}

function stopCaptioning() {
  streamingCaptionWorker?.postMessage({ type: 'reset' });
  captionVoiceActive = false;
  captionStreamOpen = false;
  captionRecognitionPending = false;
  syncCaptionActivityIndicator();
  teardownCaptionCapture();
  setSpeechStatus(captionModelState === 'ready' ? '字幕已暂停，模型仍保存在本机' : '字幕关闭');
}

function stopAudio() {
  cancelAnimationFrame(audioFrame);
  audioFrame = 0;
  analyser = null;
  timeDomainData = null;
  currentAudioDevice = null;
  currentAudioDeviceLabel = '';
  audioSource = null;
  inputGainNode = null;
  teardownCaptionCapture();
  lastAboveThresholdMilliseconds = Number.NaN;
  lastAudioSampleMilliseconds = Number.NEGATIVE_INFINITY;
  lastSpeechActivityMilliseconds = Number.NEGATIVE_INFINITY;
  ambientNoiseFloor = 0.4;
  if (mediaStream) {
    for (const track of mediaStream.getTracks()) track.stop();
    mediaStream = null;
  }
  if (audioContext) {
    audioContext.close().catch(() => {});
    audioContext = null;
  }
  updateMeter(0);
  setMouth(false);
}

function updateMeter(level) {
  const rounded = Math.round(level);
  microphoneLevel.style.width = `${level}%`;
  microphoneLevelOutput.textContent = `${rounded}%`;
  $('.meter').setAttribute('aria-valuenow', String(rounded));
}

function monitorAudio(frameMilliseconds = performance.now()) {
  if (!analyser || !timeDomainData) return;
  audioFrame = requestAnimationFrame(monitorAudio);
  const maximumSamplesPerSecond = document.hidden ? 30 : 90;
  if (frameMilliseconds - lastAudioSampleMilliseconds < 1000 / maximumSamplesPerSecond) return;
  lastAudioSampleMilliseconds = frameMilliseconds;
  analyser.getByteTimeDomainData(timeDomainData);
  let sumSquares = 0;
  for (const sample of timeDomainData) {
    const normalized = (sample - 128) / 128;
    sumSquares += normalized * normalized;
  }
  const rms = Math.sqrt(sumSquares / timeDomainData.length);
  const level = Math.min(100, rms * 220);
  updateMeter(level);
  const nowMilliseconds = frameMilliseconds;
  const captionThreshold = Math.max(Number(draft.talkThreshold), ambientNoiseFloor * 2.35 + 0.65);
  const captionSignalAboveThreshold = draft.microphoneEnabled && level >= captionThreshold;
  if (!captionSignalAboveThreshold && nowMilliseconds - lastSpeechActivityMilliseconds > 900) {
    ambientNoiseFloor = ambientNoiseFloor * 0.985 + level * 0.015;
  }
  const startsNewUtterance = captionSignalAboveThreshold
    && !captionStreamOpen
    && nowMilliseconds - lastSpeechActivityMilliseconds > 700;
  if (captionSignalAboveThreshold) lastSpeechActivityMilliseconds = nowMilliseconds;
  const nextCaptionVoiceActive = captionSignalAboveThreshold || nowMilliseconds - lastSpeechActivityMilliseconds < 220;
  const captionVoiceStateChanged = nextCaptionVoiceActive !== captionVoiceActive;
  captionVoiceActive = nextCaptionVoiceActive;
  if (startsNewUtterance) {
    beginCaptionUtterance();
  } else if (captionVoiceStateChanged) {
    syncCaptionActivityIndicator();
  }
  if (draft.microphoneEnabled && level >= draft.talkThreshold) lastAboveThresholdMilliseconds = nowMilliseconds;
  const keepMouthOpen = shouldMouthBeOpen({
    microphoneEnabled: draft.microphoneEnabled,
    level,
    threshold: draft.talkThreshold,
    smoothingSeconds: draft.mouthSmoothing,
    nowMilliseconds,
    lastAboveThresholdMilliseconds
  });
  setMouth(keepMouthOpen);
  if (!keepMouthOpen && level < draft.talkThreshold) {
    lastAboveThresholdMilliseconds = Number.NaN;
  }
}

function normalizeMicrophoneLabel(label = '') {
  return String(label)
    .replace(/^(default|communications)\s*[-–—:]\s*/iu, '')
    .replace(/（[^()（）]*）|\([^()（）]*\)$/gu, '')
    .trim()
    .toLocaleLowerCase();
}

function isMacBuiltInMicrophone(device) {
  const label = String(device?.label || '');
  return /(?:macbook|built[- ]?in|internal|内建|内置).*(?:microphone|mic|麦克风)|(?:microphone|mic|麦克风).*(?:macbook|built[- ]?in|internal|内建|内置)/iu.test(label);
}

async function enumerateAudioInputs() {
  if (!navigator.mediaDevices?.enumerateDevices) return [];
  const devices = await navigator.mediaDevices.enumerateDevices();
  return devices.filter((device) => device.kind === 'audioinput');
}

function findSavedMicrophone(devices, deviceId, label) {
  if (deviceId) {
    const exact = devices.find((device) => device.deviceId === deviceId);
    if (exact) return exact;
  }
  const wantedLabel = normalizeMicrophoneLabel(label);
  if (!wantedLabel || wantedLabel === normalizeMicrophoneLabel('系统默认麦克风')) return null;
  return devices.find((device) => {
    const candidate = normalizeMicrophoneLabel(device.label);
    return candidate && (candidate === wantedLabel
      || candidate.includes(wantedLabel)
      || wantedLabel.includes(candidate));
  }) || null;
}

function microphoneConstraints(deviceId = '') {
  return {
    audio: deviceId
      ? { deviceId: { exact: deviceId }, echoCancellation: true, noiseSuppression: true, autoGainControl: true }
      : { echoCancellation: true, noiseSuppression: true, autoGainControl: true },
    video: false
  };
}

async function startAudio(deviceId = '') {
  stopAudio();
  if (!draft.microphoneEnabled) return;
  if (!navigator.mediaDevices?.getUserMedia) {
    showMicrophoneMessage('当前环境不支持麦克风访问。');
    return;
  }

  try {
    if (draft.inputSourceType === 'system') {
      mediaStream = await navigator.mediaDevices.getDisplayMedia({ audio: true, video: true });
      for (const track of mediaStream.getVideoTracks()) track.stop();
      if (mediaStream.getAudioTracks().length === 0) throw new Error('系统没有返回可用的扬声器音频');
    } else {
      try {
        mediaStream = await navigator.mediaDevices.getUserMedia(microphoneConstraints(deviceId));
      } catch (initialError) {
        if (!deviceId) throw initialError;
        mediaStream = await navigator.mediaDevices.getUserMedia(microphoneConstraints());
      }
      let devices = await enumerateAudioInputs();
      let preferredDevice = findSavedMicrophone(
        devices,
        deviceId,
        draft.microphoneDeviceLabel
      );
      const usesSystemDefaultPreference = !deviceId
        && normalizeMicrophoneLabel(draft.microphoneDeviceLabel)
          === normalizeMicrophoneLabel('系统默认麦克风');
      if (!preferredDevice && usesSystemDefaultPreference && /Macintosh|Mac OS X/iu.test(navigator.userAgent)) {
        preferredDevice = devices.find(isMacBuiltInMicrophone) || null;
      }
      const activeDeviceId = mediaStream.getAudioTracks()[0]?.getSettings().deviceId || '';
      if (preferredDevice?.deviceId && preferredDevice.deviceId !== activeDeviceId) {
        for (const track of mediaStream.getTracks()) track.stop();
        mediaStream = await navigator.mediaDevices.getUserMedia(
          microphoneConstraints(preferredDevice.deviceId)
        );
      }
    }
    audioContext = new AudioContext();
    await audioContext.resume();
    audioSource = audioContext.createMediaStreamSource(mediaStream);
    inputGainNode = audioContext.createGain();
    inputGainNode.gain.value = inputGainLinear(draft.inputGainDb);
    analyser = audioContext.createAnalyser();
    analyser.fftSize = 512;
    analyser.smoothingTimeConstant = 0.55;
    audioSource.connect(inputGainNode);
    inputGainNode.connect(analyser);
    timeDomainData = new Uint8Array(analyser.fftSize);
    const activeAudioTrack = mediaStream.getAudioTracks()[0];
    currentAudioDevice = activeAudioTrack?.getSettings().deviceId || deviceId || '';
    currentAudioDeviceLabel = activeAudioTrack?.label || draft.microphoneDeviceLabel || '';
    if (draft.inputSourceType === 'microphone' && currentAudioDeviceLabel) {
      $('#microphonePicker').textContent = currentAudioDeviceLabel;
    }
    showMicrophoneMessage('');
    if (draft.bubbleEnabled) setupCaptionCapture();
    monitorAudio();
  } catch (error) {
    const sourceName = draft.inputSourceType === 'system' ? '系统声音' : '输入设备';
    showMicrophoneMessage(`无法启用${sourceName}：${error?.message || '请检查系统权限'}`);
    setMouth(false);
  }
}

async function listMicrophones() {
  if (!draft.microphoneEnabled) return [];
  if (draft.inputSourceType === 'microphone' && !mediaStream) await startAudio(draft.microphoneDeviceId);
  try {
    if (!navigator.mediaDevices?.enumerateDevices) return [];
    return await enumerateAudioInputs();
  } catch (error) {
    showMicrophoneMessage(`无法读取麦克风列表：${error?.message || '未知错误'}`);
    return [];
  }
}

function handleMediaDeviceChange() {
  window.clearTimeout(mediaDeviceChangeTimer);
  mediaDeviceChangeTimer = window.setTimeout(async () => {
    if (!draft.microphoneEnabled || draft.inputSourceType !== 'microphone') return;
    try {
      const devices = await enumerateAudioInputs();
      const savedDevice = findSavedMicrophone(
        devices,
        draft.microphoneDeviceId,
        draft.microphoneDeviceLabel
      );
      const usesSystemDefaultPreference = !draft.microphoneDeviceId
        && normalizeMicrophoneLabel(draft.microphoneDeviceLabel)
          === normalizeMicrophoneLabel('系统默认麦克风');
      const builtInDevice = usesSystemDefaultPreference
        && /Macintosh|Mac OS X/iu.test(navigator.userAgent)
        ? devices.find(isMacBuiltInMicrophone)
        : null;
      const target = savedDevice || builtInDevice;
      const activeStillAvailable = devices.some((device) => device.deviceId === currentAudioDevice);
      if (!activeStillAvailable || (target?.deviceId && target.deviceId !== currentAudioDevice)) {
        await startAudio(draft.microphoneDeviceId);
      }
    } catch (error) {
      showMicrophoneMessage(`音频设备变更后无法恢复：${error?.message || '未知错误'}`);
    }
  }, 350);
}

async function openMicrophoneMenu() {
  if (!microphoneMenu.hidden) {
    microphoneMenu.hidden = true;
    return;
  }
  microphoneMenu.replaceChildren();
  const loading = document.createElement('button');
  loading.type = 'button';
  loading.disabled = true;
  loading.textContent = '正在读取设备…';
  microphoneMenu.append(loading);
  microphoneMenu.hidden = false;

  const devices = await listMicrophones();
  microphoneMenu.replaceChildren();

  const systemOption = document.createElement('button');
  systemOption.type = 'button';
  systemOption.textContent = '系统声音（当前默认输出）';
  systemOption.title = '监听扬声器/桌面播放的声音';
  systemOption.setAttribute('aria-current', String(draft.inputSourceType === 'system'));
  systemOption.addEventListener('click', async () => {
    draft.inputSourceType = 'system';
    draft.microphoneDeviceId = '';
    draft.microphoneDeviceLabel = systemOption.textContent;
    $('#microphonePicker').textContent = systemOption.textContent;
    microphoneMenu.hidden = true;
    await startAudio();
  });
  microphoneMenu.append(systemOption);

  const defaultMicrophone = document.createElement('button');
  defaultMicrophone.type = 'button';
  defaultMicrophone.textContent = '系统默认麦克风';
  defaultMicrophone.setAttribute('aria-current', String(draft.inputSourceType === 'microphone' && !draft.microphoneDeviceId));
  defaultMicrophone.addEventListener('click', async () => {
    draft.inputSourceType = 'microphone';
    draft.microphoneDeviceId = '';
    draft.microphoneDeviceLabel = defaultMicrophone.textContent;
    $('#microphonePicker').textContent = defaultMicrophone.textContent;
    microphoneMenu.hidden = true;
    await startAudio();
  });
  microphoneMenu.append(defaultMicrophone);

  devices.forEach((device, index) => {
    const option = document.createElement('button');
    const label = device.label || `麦克风 ${index + 1}`;
    option.textContent = label;
    option.title = label;
    option.setAttribute('aria-current', String(device.deviceId === currentAudioDevice));
    option.addEventListener('click', async () => {
      draft.inputSourceType = 'microphone';
      draft.microphoneDeviceId = device.deviceId;
      draft.microphoneDeviceLabel = label;
      $('#microphonePicker').textContent = label;
      microphoneMenu.hidden = true;
      await startAudio(device.deviceId);
    });
    microphoneMenu.append(option);
  });
}

function openSettings() {
  hideWindowControls();
  draft = deepCopy(persisted);
  populateForm(draft);
  settingsDialog.showModal();
  applySettingsPreview(draft);
  updatePointerAcceptance();
}

async function closeSettings(save) {
  microphoneMenu.hidden = true;
  if (!save) {
    draft = deepCopy(persisted);
    populateForm(draft);
    applyVisualSettings(draft);
    resetBlinkSchedule();
    await startAudio(draft.microphoneDeviceId);
    if (draft.bubbleEnabled) startCaptioning();
    else stopCaptioning();
  }
  settingsDialog.close();
  updatePointerAcceptance();
}

settingsForm.addEventListener('input', (event) => {
  readFormIntoDraft();
  updateOutputs();
  updateBackgroundControls();
  applyVisualSettings(draft);
  showValidation();

  if (event.target.matches('#blinkIntervalMin, #blinkIntervalMax, #blinkDurationMin, #blinkDurationMax, #doubleBlinkProbability, #doubleBlinkGapMin, #doubleBlinkGapMax')) {
    if (validateSettings(draft).length === 0) resetBlinkSchedule();
  }
  if (event.target.matches('#bubbleEnabled')) {
    if (draft.bubbleEnabled) startCaptioning();
    else stopCaptioning();
  }
});

settingsForm.addEventListener('submit', async (event) => {
  event.preventDefault();
  readFormIntoDraft();
  const errors = showValidation();
  if (errors.length) return;
  saveButton.disabled = true;
  saveButton.textContent = '保存中…';
  try {
    const safeDraft = normalizeSettings(draft);
    safeDraft.pendingBackgroundPath = draft.pendingBackgroundPath;
    safeDraft.backgroundImageName = draft.pendingBackgroundName || draft.backgroundImageName;
    persisted = normalizeSettings(await api.saveSettings(safeDraft));
    draft = deepCopy(persisted);
    populateForm(draft);
    applyVisualSettings(draft);
    settingsDialog.close();
    updatePointerAcceptance();
  } catch (error) {
    validationMessage.hidden = false;
    validationMessage.textContent = `保存失败：${error?.message || '未知错误'}`;
  } finally {
    saveButton.disabled = false;
    saveButton.textContent = '保存';
  }
});

$('#cancelSettings').addEventListener('click', () => closeSettings(false));
$('#aboutAuthor').addEventListener('click', () => aboutDialog.showModal());
$('#closeAbout').addEventListener('click', () => aboutDialog.close());
aboutDialog.addEventListener('cancel', (event) => {
  event.preventDefault();
  aboutDialog.close();
});
settingsDialog.addEventListener('cancel', (event) => {
  event.preventDefault();
  closeSettings(false);
});

$('#microphoneEnabled').addEventListener('change', async () => {
  draft.microphoneEnabled = $('#microphoneEnabled').checked;
  $('#microphonePicker').disabled = !draft.microphoneEnabled;
  if (draft.microphoneEnabled) await startAudio(draft.microphoneDeviceId);
  else stopAudio();
  if (draft.bubbleEnabled) startCaptioning();
});

$('#microphonePicker').addEventListener('click', openMicrophoneMenu);

$('#prepareSpeechModel').addEventListener('click', prepareSpeechModel);

$('#pauseSpeechModel').addEventListener('click', async () => {
  handleSpeechModelUpdate(await api.pauseSpeechModel());
});

$('#stopSpeechModel').addEventListener('click', async () => {
  handleSpeechModelUpdate(await api.stopSpeechModel());
});

$('#deleteSpeechCache').addEventListener('click', async () => {
  disposeCaptionWorkers();
  handleSpeechModelUpdate(await api.deleteSpeechModel());
});

$('#uninstallSpeechModel').addEventListener('click', async () => {
  persisted = normalizeSettings({ ...persisted, bubbleEnabled: false });
  await api.saveSettings(persisted);
  draft.bubbleEnabled = false;
  $('#bubbleEnabled').checked = false;
  stopCaptioning();
  applyVisualSettings(draft);
  disposeCaptionWorkers();
  handleSpeechModelUpdate(await api.deleteSpeechModel());
});

$('#loadSystemFonts').addEventListener('click', async () => {
  if (!window.queryLocalFonts) {
    setSpeechStatus('当前系统不支持读取字体，请使用预设字体。');
    return;
  }
  const button = $('#loadSystemFonts');
  button.disabled = true;
  button.textContent = '读取中…';
  try {
    const fonts = await window.queryLocalFonts();
    const families = [...new Set(fonts.map((font) => font.family).filter(Boolean))]
      .sort((left, right) => left.localeCompare(right));
    for (const family of families) ensureFontOption(family);
    setSpeechStatus(`已读取 ${families.length} 种系统字体`);
  } catch (error) {
    setSpeechStatus(`无法读取系统字体：${error?.message || '权限被拒绝'}`);
  } finally {
    button.disabled = false;
    button.textContent = '读取系统字体';
  }
});

$('#chooseBackground').addEventListener('click', async () => {
  const selection = await api.chooseBackground();
  if (!selection) return;
  draft.pendingBackgroundPath = selection.sourcePath;
  draft.pendingBackgroundUrl = selection.url;
  draft.pendingBackgroundName = selection.name;
  updateBackgroundControls();
  applyVisualSettings(draft);
});

document.addEventListener('pointerdown', (event) => {
  if (!microphoneMenu.hidden && !event.target.closest('.setting-label-stack')) microphoneMenu.hidden = true;
});

function hideWindowControls() {
  window.clearTimeout(windowControlsTimer);
  windowControlsTimer = 0;
  windowControlsVisible = false;
  windowControls.classList.remove('visible');
  windowControls.setAttribute('aria-hidden', 'true');
  windowControls.inert = true;
  updateBackgroundLayers(draft);
  updatePointerAcceptance();
}

function showWindowControls() {
  window.clearTimeout(windowControlsTimer);
  windowControlsVisible = true;
  windowControls.classList.add('visible');
  windowControls.setAttribute('aria-hidden', 'false');
  windowControls.inert = false;
  updateBackgroundLayers(draft);
  updatePointerAcceptance();
  windowControlsTimer = window.setTimeout(hideWindowControls, 5000);
}

$('#quitButton').addEventListener('click', () => api.quit());
$('#maximizeButton').addEventListener('click', () => api.toggleMaximize());
$('#minimizeButton').addEventListener('click', () => api.minimize());
avatar.addEventListener('click', () => {
  if (suppressAvatarClick) {
    suppressAvatarClick = false;
    return;
  }
  showWindowControls();
});
avatar.addEventListener('dblclick', (event) => {
  if (!suppressAvatarClick) openSettings();
  event.preventDefault();
});

function canStartWindowDrag(event) {
  if (event.button !== 0) return null;
  const target = event.target instanceof Element ? event.target : null;
  if (!target || target.closest('button, input, select, textarea, a, #windowControls, #speechBubble')) return null;
  if (target.closest('.settings-header')) return 'settings';
  if (target.closest('#characterAnchor')) return 'avatar';
  if (!settingsDialog.open && (draft.backgroundType !== 'transparent' || windowControlsVisible)) return 'background';
  return null;
}

document.addEventListener('pointerdown', (event) => {
  const kind = canStartWindowDrag(event);
  if (!kind) return;
  event.preventDefault();
  dragCandidate = {
    pointerId: event.pointerId,
    kind,
    startX: event.screenX,
    startY: event.screenY,
    dragging: false
  };
  try { event.target.setPointerCapture?.(event.pointerId); } catch {}
});

document.addEventListener('pointermove', (event) => {
  lastPointer = { x: event.clientX, y: event.clientY };
  updatePointerAcceptance(lastPointer);
  if (bubbleDrag && bubbleDrag.pointerId === event.pointerId) {
    const deltaX = event.clientX - bubbleDrag.startX;
    const deltaY = event.clientY - bubbleDrag.startY;
    draft.bubblePositionX = Math.max(-600, Math.min(600, bubbleDrag.positionX + deltaX));
    draft.bubblePositionY = Math.max(-500, Math.min(500, bubbleDrag.positionY + deltaY));
    $('#bubblePositionX').value = draft.bubblePositionX;
    $('#bubblePositionY').value = draft.bubblePositionY;
    updateOutputs();
    applyVisualSettings(draft);
    showBubbleAnchor();
    event.preventDefault();
    return;
  }
  if (!dragCandidate || dragCandidate.pointerId !== event.pointerId) return;
  const distance = Math.hypot(event.screenX - dragCandidate.startX, event.screenY - dragCandidate.startY);
  if (!dragCandidate.dragging && distance >= 3) {
    dragCandidate.dragging = true;
    setMouseIgnored(false);
    api.startDrag({ x: dragCandidate.startX, y: dragCandidate.startY });
  }
  if (dragCandidate.dragging) {
    event.preventDefault();
    api.moveDrag({ x: event.screenX, y: event.screenY });
  }
});

function finishWindowDrag(event) {
  if (bubbleDrag && (event.pointerId == null || bubbleDrag.pointerId === event.pointerId)) {
    const shouldPersist = !settingsDialog.open;
    bubbleDrag = null;
    speechBubble.classList.remove('dragging');
    if (shouldPersist) {
      persisted = normalizeSettings({ ...persisted, bubblePositionX: draft.bubblePositionX, bubblePositionY: draft.bubblePositionY });
      api.saveSettings(persisted).catch(() => {});
    }
    showBubbleAnchor();
    updatePointerAcceptance();
    return;
  }
  if (!dragCandidate || (event.pointerId != null && dragCandidate.pointerId !== event.pointerId)) return;
  if (dragCandidate.dragging && dragCandidate.kind === 'avatar') {
    suppressAvatarClick = true;
    window.setTimeout(() => { suppressAvatarClick = false; }, 0);
  }
  if (dragCandidate.dragging) api.endDrag();
  dragCandidate = null;
  updatePointerAcceptance();
}

document.addEventListener('pointerup', finishWindowDrag);
document.addEventListener('pointercancel', finishWindowDrag);

function showBubbleAnchor() {
  window.clearTimeout(bubbleAnchorTimer);
  if (draft.bubblePositionLocked || !draft.bubbleEnabled) {
    speechBubble.classList.remove('anchor-visible');
    return;
  }
  speechBubble.classList.add('anchor-visible');
  bubbleAnchorTimer = window.setTimeout(() => {
    if (!bubbleDrag) speechBubble.classList.remove('anchor-visible');
    updatePointerAcceptance();
  }, 5000);
}

speechBubble.addEventListener('click', (event) => {
  if (draft.bubblePositionLocked) return;
  event.stopPropagation();
  showBubbleAnchor();
});

speechBubble.addEventListener('pointerdown', (event) => {
  if (event.button !== 0 || draft.bubblePositionLocked || settingsDialog.open) return;
  event.stopPropagation();
  event.preventDefault();
  bubbleDrag = {
    pointerId: event.pointerId,
    startX: event.clientX,
    startY: event.clientY,
    positionX: Number(draft.bubblePositionX),
    positionY: Number(draft.bubblePositionY)
  };
  speechBubble.classList.add('dragging');
  showBubbleAnchor();
  try { speechBubble.setPointerCapture(event.pointerId); } catch {}
});

api.onPointerPosition?.((point) => {
  if (!point || !Number.isFinite(point.x) || !Number.isFinite(point.y)) return;
  lastPointer = point;
  updatePointerAcceptance(point);
});

async function initialize() {
  for (const filename of [
    'Eye-o-Mouth-o.PNG',
    'Eye-c-Mouth-o.PNG',
    'Eye-c-Mouth-c.PNG',
    'Eye-o-Mouth-c.PNG'
  ]) {
    const image = new Image();
    image.src = new URL(`../input/${filename}`, import.meta.url).href;
  }

  sensitiveVocabulary = await api.loadSensitiveVocabulary?.() || [];
  persisted = normalizeSettings(await api.loadSettings());
  draft = deepCopy(persisted);
  populateForm(draft);
  applyVisualSettings(draft);
  setAvatarImage();
  setCaptionModelState('idle', '字幕模型尚未准备');
  api.onSpeechModelUpdate?.(handleSpeechModelUpdate);
  handleSpeechModelUpdate(await api.getSpeechModelStatus());
  resetBlinkSchedule();
  navigator.mediaDevices?.addEventListener?.('devicechange', handleMediaDeviceChange);
  await startAudio(draft.microphoneDeviceId);
  if (draft.bubbleEnabled) startCaptioning();
}

if (globalThis.ResizeObserver) {
  new ResizeObserver(() => applySettingsPreview(draft)).observe($('#settingsPreview'));
}

initialize();
