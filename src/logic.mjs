export const DEFAULT_SETTINGS = Object.freeze({
  microphoneEnabled: true,
  inputSourceType: 'microphone',
  microphoneDeviceId: '',
  microphoneDeviceLabel: '系统默认麦克风',
  inputGainDb: 0,
  talkThreshold: 12,
  mouthSmoothing: 0.1,
  characterScale: 100,
  characterMirrored: false,
  backgroundType: 'color',
  backgroundColor: '#43b7ae',
  backgroundImagePath: '',
  backgroundImageUrl: '',
  backgroundImageName: '',
  backgroundBlur: 0,
  shadowEnabled: true,
  shadowOpacity: 20,
  shadowBlur: 50,
  alwaysOnTop: false,
  shakeStrength: 5,
  shakeStrengthY: 5,
  shakeFrequency: 12,
  shakeEasing: 'ease-out',
  blinkIntervalMin: 3,
  blinkIntervalMax: 5,
  blinkDurationMin: 0.1,
  blinkDurationMax: 0.3,
  doubleBlinkProbability: 10,
  doubleBlinkGapMin: 0.3,
  doubleBlinkGapMax: 0.5,
  bubbleEnabled: true,
  bubbleShape: 'dialogue',
  bubbleStrokeColor: '#302a29',
  bubbleStrokeOpacity: 100,
  bubbleBackgroundColor: '#ffffff',
  bubbleBackgroundOpacity: 100,
  bubbleTextColor: '#1d2726',
  bubbleFontFamily: 'system-ui',
  bubbleFontSize: 17,
  bubblePositionX: 285,
  bubblePositionY: -165,
  bubbleScaleZ: 75,
  bubbleMirrored: false,
  bubblePositionLocked: false,
  bubbleAnimationDuration: 0.72
});

export function downsampleAudio(input, inputRate, outputRate = 16000) {
  // The worker takes ownership of the result. Keep buffered input usable at 16 kHz.
  if (inputRate === outputRate) return input.slice();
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

export function clamp(value, minimum, maximum) {
  return Math.min(maximum, Math.max(minimum, value));
}

export function finiteNumber(value, fallback) {
  const parsed = Number(value);
  return Number.isFinite(parsed) ? parsed : fallback;
}

export function randomBetween(minimum, maximum, random = Math.random) {
  const low = Math.min(minimum, maximum);
  const high = Math.max(minimum, maximum);
  return low + random() * (high - low);
}

export function normalizeSettings(value = {}) {
  const input = { ...DEFAULT_SETTINGS, ...(value || {}) };
  const normalized = {
    ...input,
    microphoneEnabled: Boolean(input.microphoneEnabled),
    inputSourceType: input.inputSourceType === 'system' ? 'system' : 'microphone',
    inputGainDb: clamp(finiteNumber(input.inputGainDb, DEFAULT_SETTINGS.inputGainDb), -15, 15),
    talkThreshold: clamp(finiteNumber(input.talkThreshold, DEFAULT_SETTINGS.talkThreshold), 0, 100),
    mouthSmoothing: clamp(finiteNumber(input.mouthSmoothing, DEFAULT_SETTINGS.mouthSmoothing), 0, 0.5),
    characterScale: clamp(finiteNumber(input.characterScale, DEFAULT_SETTINGS.characterScale), 0, 200),
    characterMirrored: Boolean(input.characterMirrored),
    backgroundBlur: clamp(finiteNumber(input.backgroundBlur, DEFAULT_SETTINGS.backgroundBlur), 0, 100),
    shadowEnabled: Boolean(input.shadowEnabled),
    shadowOpacity: clamp(finiteNumber(input.shadowOpacity, DEFAULT_SETTINGS.shadowOpacity), 0, 100),
    shadowBlur: clamp(finiteNumber(input.shadowBlur, DEFAULT_SETTINGS.shadowBlur), 0, 100),
    alwaysOnTop: Boolean(input.alwaysOnTop),
    shakeStrength: Math.max(0, finiteNumber(input.shakeStrength, DEFAULT_SETTINGS.shakeStrength)),
    shakeStrengthY: Math.max(0, finiteNumber(input.shakeStrengthY, DEFAULT_SETTINGS.shakeStrengthY)),
    shakeFrequency: Math.max(0.1, finiteNumber(input.shakeFrequency, DEFAULT_SETTINGS.shakeFrequency)),
    blinkIntervalMin: clamp(finiteNumber(input.blinkIntervalMin, DEFAULT_SETTINGS.blinkIntervalMin), 0.1, 600),
    blinkIntervalMax: clamp(finiteNumber(input.blinkIntervalMax, DEFAULT_SETTINGS.blinkIntervalMax), 0.1, 600),
    blinkDurationMin: clamp(finiteNumber(input.blinkDurationMin, DEFAULT_SETTINGS.blinkDurationMin), 0.03, 10),
    blinkDurationMax: clamp(finiteNumber(input.blinkDurationMax, DEFAULT_SETTINGS.blinkDurationMax), 0.03, 10),
    doubleBlinkProbability: clamp(finiteNumber(input.doubleBlinkProbability, DEFAULT_SETTINGS.doubleBlinkProbability), 0, 100),
    doubleBlinkGapMin: clamp(finiteNumber(input.doubleBlinkGapMin, DEFAULT_SETTINGS.doubleBlinkGapMin), 0.03, 10),
    doubleBlinkGapMax: clamp(finiteNumber(input.doubleBlinkGapMax, DEFAULT_SETTINGS.doubleBlinkGapMax), 0.03, 10),
    bubbleEnabled: Boolean(input.bubbleEnabled),
    bubbleMirrored: Boolean(input.bubbleMirrored),
    bubblePositionLocked: Boolean(input.bubblePositionLocked),
    bubbleStrokeOpacity: clamp(finiteNumber(input.bubbleStrokeOpacity, DEFAULT_SETTINGS.bubbleStrokeOpacity), 0, 100),
    bubbleBackgroundOpacity: clamp(finiteNumber(input.bubbleBackgroundOpacity, DEFAULT_SETTINGS.bubbleBackgroundOpacity), 0, 100),
    bubbleFontSize: clamp(finiteNumber(input.bubbleFontSize, DEFAULT_SETTINGS.bubbleFontSize), 12, 64),
    bubblePositionX: clamp(finiteNumber(input.bubblePositionX, DEFAULT_SETTINGS.bubblePositionX), -1000, 1000),
    bubblePositionY: clamp(finiteNumber(input.bubblePositionY, DEFAULT_SETTINGS.bubblePositionY), -1000, 1000),
    bubbleScaleZ: clamp(finiteNumber(input.bubbleScaleZ, DEFAULT_SETTINGS.bubbleScaleZ), 50, 200),
    bubbleAnimationDuration: clamp(finiteNumber(input.bubbleAnimationDuration, DEFAULT_SETTINGS.bubbleAnimationDuration), 0.05, 1.5)
  };

  if (!['color', 'image', 'transparent'].includes(normalized.backgroundType)) {
    normalized.backgroundType = DEFAULT_SETTINGS.backgroundType;
  }
  if (!['dialogue', 'thought', 'rectangle', 'ellipse', 'rounded', 'explosion', 'american'].includes(normalized.bubbleShape)) {
    normalized.bubbleShape = DEFAULT_SETTINGS.bubbleShape;
  }
  if (!['none', 'linear', 'ease-in', 'ease-out'].includes(normalized.shakeEasing)) {
    normalized.shakeEasing = DEFAULT_SETTINGS.shakeEasing;
  }
  return normalized;
}

export function validateSettings(settings) {
  const errors = [];
  const finiteFields = [
    ['shakeStrength', '震动强度'],
    ['shakeStrengthY', 'Y 轴震动强度'],
    ['shakeFrequency', '震动频率'],
    ['blinkIntervalMin', '眨眼间隔最短时长'],
    ['blinkIntervalMax', '眨眼间隔最长时长'],
    ['blinkDurationMin', '闭眼最短时长'],
    ['blinkDurationMax', '闭眼最长时长'],
    ['doubleBlinkProbability', '快速眨眼概率'],
    ['doubleBlinkGapMin', '快速眨眼间隔最短时长'],
    ['doubleBlinkGapMax', '快速眨眼间隔最长时长']
  ];
  for (const [key, label] of finiteFields) {
    if (!Number.isFinite(Number(settings[key]))) errors.push(`${label}必须是数字`);
  }
  if (Number(settings.shakeStrength) < 0) errors.push('X 轴震动强度不能小于 0');
  if (Number(settings.shakeStrengthY) < 0) errors.push('Y 轴震动强度不能小于 0');
  if (Number(settings.shakeFrequency) <= 0) errors.push('震动频率必须大于 0');
  if (Number(settings.blinkIntervalMin) > Number(settings.blinkIntervalMax)) errors.push('眨眼间隔最短时长不能大于最长时长');
  if (Number(settings.blinkDurationMin) > Number(settings.blinkDurationMax)) errors.push('闭眼最短时长不能大于最长时长');
  if (Number(settings.doubleBlinkGapMin) > Number(settings.doubleBlinkGapMax)) errors.push('快速眨眼间隔最短时长不能大于最长时长');
  if (Number(settings.doubleBlinkProbability) < 0 || Number(settings.doubleBlinkProbability) > 100) errors.push('快速眨眼概率必须在 0–100% 之间');
  for (const key of ['blinkIntervalMin', 'blinkIntervalMax', 'blinkDurationMin', 'blinkDurationMax', 'doubleBlinkGapMin', 'doubleBlinkGapMax']) {
    if (Number(settings[key]) <= 0) errors.push('所有时长都必须大于 0');
  }
  return [...new Set(errors)];
}

export function avatarFilename(eyesClosed, mouthOpen) {
  return `Eye-${eyesClosed ? 'c' : 'o'}-Mouth-${mouthOpen ? 'o' : 'c'}.PNG`;
}

export function shouldMouthBeOpen({
  microphoneEnabled,
  level,
  threshold,
  smoothingSeconds,
  nowMilliseconds,
  lastAboveThresholdMilliseconds
}) {
  if (!microphoneEnabled) return false;
  if (level >= threshold) return true;
  if (!Number.isFinite(lastAboveThresholdMilliseconds)) return false;
  const holdMilliseconds = clamp(finiteNumber(smoothingSeconds, 0), 0, 0.5) * 1000;
  return nowMilliseconds - lastAboveThresholdMilliseconds < holdMilliseconds;
}

export function pointInRectangle(point, rectangle) {
  if (!point || !rectangle) return false;
  return point.x >= rectangle.left && point.x <= rectangle.right && point.y >= rectangle.top && point.y <= rectangle.bottom;
}

export function shouldWindowAcceptPointer({
  backgroundType,
  controlsVisible,
  dialogOpen,
  point,
  avatarRectangle,
  bubbleEnabled = false,
  bubbleLocked = true,
  bubbleRectangle = null
}) {
  if (dialogOpen || controlsVisible || backgroundType !== 'transparent') return true;
  if (bubbleEnabled && bubbleLocked && pointInRectangle(point, bubbleRectangle)) return false;
  return pointInRectangle(point, avatarRectangle)
    || (bubbleEnabled && !bubbleLocked && pointInRectangle(point, bubbleRectangle));
}

export function latestCaptionSentence(value, maximumLength = 260) {
  const text = String(value || '').replace(/\s+/g, ' ').trim();
  if (!text) return '';
  const parts = text.match(/[^。！？!?\.]+[。！？!?\.]?/gu) || [text];
  const last = parts.at(-1)?.trim() || text;
  return last.length > maximumLength ? `…${last.slice(-(maximumLength - 1))}` : last;
}

export function recentCaptionWindow(value, maximumLength = 80) {
  const text = String(value || '').replace(/\s+/gu, ' ').trim();
  if (!text || text.length <= maximumLength) return text;
  const clauses = text.match(/[^，,。.!！？?；;：:]+[，,。.!！？?；;：:]*\s*/gu) || [text];
  const kept = [];
  let length = 0;
  for (let index = clauses.length - 1; index >= 0; index -= 1) {
    const clause = clauses[index];
    if (kept.length && length + clause.length > maximumLength) break;
    kept.unshift(clause);
    length += clause.length;
  }
  const result = kept.join('');
  if (result.length <= maximumLength) return result;
  const tail = result.slice(-maximumLength);
  if (/[a-z0-9]/iu.test(result.at(-maximumLength - 1)) && /^[a-z0-9]/iu.test(tail)) {
    return tail.replace(/^\S+\s+/u, '');
  }
  return tail.trimStart();
}

export function inputGainLinear(decibels) {
  return 10 ** (clamp(finiteNumber(decibels, 0), -15, 15) / 20);
}

function transcriptTokens(value) {
  return String(value || '').toLocaleLowerCase().match(/[\u3400-\u9fff]|[a-z]+(?:'[a-z]+)?|\d+/gu) || [];
}

function transcriptRepetitionScore(value) {
  const tokens = transcriptTokens(value);
  if (tokens.length < 2) return 0;
  let repeated = 0;
  for (let index = 1; index < tokens.length; index += 1) {
    if (tokens[index] === tokens[index - 1]) repeated += 1;
  }
  for (let index = 3; index < tokens.length; index += 1) {
    if (tokens[index] === tokens[index - 2] && tokens[index - 1] === tokens[index - 3]) repeated += 0.5;
  }
  return repeated / tokens.length;
}

function transcriptSequenceSimilarity(leftValue, rightValue) {
  const left = transcriptTokens(leftValue);
  const right = transcriptTokens(rightValue);
  if (!left.length || !right.length) return 0;
  const row = new Uint16Array(right.length + 1);
  for (let leftIndex = 1; leftIndex <= left.length; leftIndex += 1) {
    let diagonal = 0;
    for (let rightIndex = 1; rightIndex <= right.length; rightIndex += 1) {
      const previous = row[rightIndex];
      row[rightIndex] = left[leftIndex - 1] === right[rightIndex - 1]
        ? diagonal + 1
        : Math.max(row[rightIndex], row[rightIndex - 1]);
      diagonal = previous;
    }
  }
  return row[right.length] / Math.max(left.length, right.length);
}

export function isLikelyTranscriptHallucination(value) {
  const tokens = transcriptTokens(value);
  if (tokens.length < 6) return false;
  const unique = new Set(tokens);
  if (unique.size <= 2 && tokens.length >= 8) return true;
  for (let width = 1; width <= Math.min(4, Math.floor(tokens.length / 3)); width += 1) {
    if (tokens.length < width * 3) continue;
    if (tokens.every((token, index) => token === tokens[index % width])) return true;
  }
  return unique.size / tokens.length < 0.22;
}

export function sanitizeTranscript(value, maximumLength = 260) {
  const text = String(value || '')
    .normalize('NFKC')
    .replace(/<\|[^|]+\|>/gu, '')
    .replace(/\[(?:blank_audio|silence|music|noise|applause)\]/giu, '')
    .replace(/（(?:静音|音乐|噪声|掌声)）/gu, '')
    .replace(/\s+/gu, ' ')
    .replace(/\s*([，。！？；：、])\s*/gu, '$1')
    .replace(/([,，。.!！?？])\1{2,}/gu, '$1')
    .trim();
  if (!text || isLikelyTranscriptHallucination(text)) return '';
  return text.length > maximumLength ? `…${text.slice(-(maximumLength - 1))}` : text;
}

export function normalizeTranscriptCase(value, { final = false } = {}) {
  const lower = String(value || '').replace(/[A-Z]+/gu, (match) => match.toLocaleLowerCase('en-US'));
  if (!final) return lower;
  return lower.replace(/(^|[.!?。！？]\s*)([a-z])/gu,
    (_match, prefix, letter) => `${prefix}${letter.toLocaleUpperCase('en-US')}`);
}

export function filterSensitiveWords(value, vocabulary = [], replacement = '【文明用语】') {
  return createSensitiveWordFilter(vocabulary, replacement)(value);
}

// Compile the vocabulary once when it is loaded, then reuse it for partial
// and final captions. Sequential replacements and the original precedence matter.
export function createSensitiveWordFilter(vocabulary = [], replacement = '【文明用语】') {
  const mappedRules = (vocabulary || []).map((item) => {
    if (item && typeof item === 'object') {
      return {
        word: String(item.word || '').normalize('NFKC').trim(),
        replacement: String(item.replacement || '【文明用语】').trim()
      };
    }
    return {
      word: String(item || '').normalize('NFKC').trim(),
      replacement
    };
  }).filter((item) => item.word);
  const isLatinWord = word => /^[a-z0-9_]+$/iu.test(word);
  // A shorter whole-word token cannot match inside a longer word. Keep
  // both rules in that case so the longer explicit entry remains effective.
  const rules = mappedRules.filter((candidate) => !mappedRules.some((other) =>
    other !== candidate
    && other.replacement === candidate.replacement
    && other.word.length < candidate.word.length
    && !isLatinWord(other.word)
    && candidate.word.toLocaleLowerCase().includes(other.word.toLocaleLowerCase())))
    .sort((left, right) => right.word.length - left.word.length);
  const seen = new Set();
  const compiled = [];
  for (const rule of rules) {
    const word = rule.word;
    const identity = word.toLocaleLowerCase();
    if (seen.has(identity)) continue;
    seen.add(identity);
    const escaped = word.replace(/[.*+?^${}()|[\]\\]/gu, '\\$&');
    const expression = isLatinWord(word)
      ? new RegExp(`(?<![a-z0-9_])${escaped}(?![a-z0-9_])`, 'giu')
      : new RegExp(escaped, 'giu');
    compiled.push({ expression, replacement: rule.replacement });
  }
  return (value) => {
    let result = String(value || '');
    for (const rule of compiled) result = result.replace(rule.expression, rule.replacement);
    return result;
  };
}

export function finalizeTranscript(value) {
  const text = sanitizeTranscript(value).replace(/[\s…]+$/gu, '');
  if (!text) return '';
  if (/[。！？.!?]$/u.test(text)) return text;
  const hanCount = (text.match(/[\u3400-\u9fff]/gu) || []).length;
  const latinCount = (text.match(/[a-z]/giu) || []).length;
  return `${text}${hanCount >= Math.max(1, latinCount / 3) ? '。' : '.'}`;
}

function formatChineseCaption(text) {
  const characters = [...text];
  let output = '';
  let clausesOnLine = 0;

  for (let index = 0; index < characters.length; index += 1) {
    const character = characters[index];
    const nextCharacter = characters.slice(index + 1).find((item) => !/\s/u.test(item)) || '';
    if (/\s/u.test(character)) {
      const previous = output.at(-1) || '';
      if (/[a-z0-9]/iu.test(previous) && /[a-z0-9]/iu.test(nextCharacter)) output += ' ';
      continue;
    }

    output += character;
    if (/[。！？!?]/u.test(character)) {
      if (nextCharacter) output += '\n';
      clausesOnLine = 0;
      continue;
    }
    if (/[，,；;：:、]/u.test(character)) {
      clausesOnLine += 1;
      if (clausesOnLine >= 2 && nextCharacter) {
        output += '\n';
        clausesOnLine = 0;
      }
      continue;
    }
  }
  return output;
}

function formatEnglishCaption(text) {
  const words = text.split(/\s+/u).filter(Boolean);
  let output = '';
  let clausesOnLine = 0;

  words.forEach((word, index) => {
    const hasNext = index < words.length - 1;
    output += word;
    if (/[.!?]$/u.test(word)) {
      if (hasNext) output += '\n';
      clausesOnLine = 0;
      return;
    }
    if (/[,;:]$/u.test(word)) {
      clausesOnLine += 1;
      if (clausesOnLine >= 2 && hasNext) {
        output += '\n';
        clausesOnLine = 0;
      } else if (hasNext) {
        output += ' ';
      }
      return;
    }

    if (hasNext) {
      output += ' ';
    }
  });
  return output;
}

export function formatCaptionForDisplay(value, {
  final = false
} = {}) {
  const clean = recentCaptionWindow(final ? finalizeTranscript(value) : sanitizeTranscript(value));
  if (!clean) return '';
  const hanCount = (clean.match(/[\u3400-\u9fff]/gu) || []).length;
  const latinCount = (clean.match(/[a-z]/giu) || []).length;
  const formatted = hanCount >= Math.max(1, latinCount / 3)
    ? formatChineseCaption(clean)
    : formatEnglishCaption(clean);
  return formatted
    .replace(/[ \t]+\n/gu, '\n')
    .replace(/\n{2,}/gu, '\n')
    .trim();
}

export function transcriptLanguage(value) {
  const text = sanitizeTranscript(value);
  const hanCount = (text.match(/[\u3400-\u9fff]/gu) || []).length;
  const latinCount = (text.match(/[a-z]/giu) || []).length;
  return hanCount >= Math.max(1, latinCount / 3) ? 'zh' : 'en';
}

export function shouldAcceptTranscriptCorrection(primaryValue, correctionValue) {
  const primary = sanitizeTranscript(primaryValue);
  const correction = sanitizeTranscript(correctionValue);
  if (!primary || !correction) return false;
  if (correction.length > Math.max(primary.length * 3.2, primary.length + 80)) return false;
  if (correction.length < Math.max(1, primary.length * 0.22)) return false;
  const primaryLanguage = transcriptLanguage(primary);
  const correctionLanguage = transcriptLanguage(correction);
  if (primary.length >= 4 && primaryLanguage !== correctionLanguage) return false;
  const primaryRepetition = transcriptRepetitionScore(primary);
  const correctionRepetition = transcriptRepetitionScore(correction);
  if (correctionRepetition > Math.max(0.06, primaryRepetition + 0.025)) return false;
  // The streaming recognizer is optimized for latency and can be phonetically far
  // from the slower whole-sentence pass. Keep a modest relationship requirement,
  // but do not reject a useful correction merely because the first draft was poor.
  const sequenceSimilarity = transcriptSequenceSimilarity(primary, correction);
  if (primary.length >= 4 && sequenceSimilarity < 0.2) return false;
  if (primary.length >= 4
    && sequenceSimilarity < 0.48
    && correctionRepetition > 0.06
    && correctionRepetition > primaryRepetition * 0.55) return false;
  const primaryTokens = new Set(transcriptTokens(primary));
  const correctionTokens = new Set(transcriptTokens(correction));
  if (primaryTokens.size < 4) return true;
  const overlap = [...primaryTokens].filter((token) => correctionTokens.has(token)).length;
  return overlap / Math.min(primaryTokens.size, correctionTokens.size || 1) >= 0.08;
}

export function hexToRgba(hex, opacityPercent) {
  const normalized = /^#[0-9a-f]{6}$/i.test(hex) ? hex.slice(1) : '000000';
  const red = Number.parseInt(normalized.slice(0, 2), 16);
  const green = Number.parseInt(normalized.slice(2, 4), 16);
  const blue = Number.parseInt(normalized.slice(4, 6), 16);
  const alpha = clamp(finiteNumber(opacityPercent, 100), 0, 100) / 100;
  return `rgba(${red}, ${green}, ${blue}, ${alpha})`;
}

export function pickShakeOffset(strength, random = Math.random) {
  const limit = Math.max(0, finiteNumber(strength, 0));
  if (limit === 0) return 0;
  const minimumMagnitude = Math.min(2, limit);
  const magnitude = randomBetween(minimumMagnitude, limit, random);
  return (random() < 0.5 ? -1 : 1) * magnitude;
}

export function makeBlinkPlan(settings, random = Math.random) {
  return {
    firstClosedSeconds: randomBetween(settings.blinkDurationMin, settings.blinkDurationMax, random),
    doubleBlink: random() * 100 < settings.doubleBlinkProbability,
    gapSeconds: randomBetween(settings.doubleBlinkGapMin, settings.doubleBlinkGapMax, random),
    secondClosedSeconds: randomBetween(settings.blinkDurationMin, settings.blinkDurationMax, random)
  };
}
