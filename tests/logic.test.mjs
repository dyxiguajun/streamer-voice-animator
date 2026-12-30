import test from 'node:test';
import assert from 'node:assert/strict';
import {
  DEFAULT_SETTINGS,
  avatarFilename,
  createSensitiveWordFilter,
  filterSensitiveWords,
  finalizeTranscript,
  formatCaptionForDisplay,
  hexToRgba,
  inputGainLinear,
  isLikelyTranscriptHallucination,
  latestCaptionSentence,
  makeBlinkPlan,
  normalizeSettings,
  normalizeTranscriptCase,
  pointInRectangle,
  pickShakeOffset,
  randomBetween,
  recentCaptionWindow,
  sanitizeTranscript,
  shouldMouthBeOpen,
  shouldAcceptTranscriptCorrection,
  shouldWindowAcceptPointer,
  transcriptLanguage,
  validateSettings
} from '../src/logic.mjs';

test('four independent eye and mouth combinations map to supplied input images', () => {
  assert.equal(avatarFilename(false, false), 'Eye-o-Mouth-c.PNG');
  assert.equal(avatarFilename(false, true), 'Eye-o-Mouth-o.PNG');
  assert.equal(avatarFilename(true, false), 'Eye-c-Mouth-c.PNG');
  assert.equal(avatarFilename(true, true), 'Eye-c-Mouth-o.PNG');
});

test('shake is always relative to zero and respects the configured uncapped strength', () => {
  assert.equal(pickShakeOffset(0, () => 0), 0);
  assert.equal(pickShakeOffset(5, () => 0), -2);
  assert.equal(pickShakeOffset(5, () => 1), 5);
  assert.equal(pickShakeOffset(22, () => 1), 22);
  for (let index = 0; index < 1000; index += 1) {
    assert.ok(Math.abs(pickShakeOffset(5)) <= 5);
  }
});

test('random intervals support floating point values and include configured range', () => {
  assert.equal(randomBetween(0.1, 0.3, () => 0), 0.1);
  assert.equal(randomBetween(0.1, 0.3, () => 0.5), 0.2);
  assert.equal(randomBetween(0.1, 0.3, () => 1), 0.3);
});

test('blink plan keeps closure and rapid-gap values in their independent ranges', () => {
  const plan = makeBlinkPlan(DEFAULT_SETTINGS, () => 0.05);
  assert.equal(plan.doubleBlink, true);
  assert.ok(plan.firstClosedSeconds >= 0.1 && plan.firstClosedSeconds <= 0.3);
  assert.ok(plan.secondClosedSeconds >= 0.1 && plan.secondClosedSeconds <= 0.3);
  assert.ok(plan.gapSeconds >= 0.3 && plan.gapSeconds <= 0.5);
});

test('normalization clamps user-limited values', () => {
  const settings = normalizeSettings({
    doubleBlinkProbability: 180,
    shakeStrength: 22,
    shakeStrengthY: 12,
    talkThreshold: -4,
    mouthSmoothing: 2,
    characterScale: 999,
    inputSourceType: 'system',
    bubbleStrokeOpacity: -8,
    bubbleBackgroundOpacity: 170,
    bubbleFontSize: 200,
    bubbleScaleZ: 900,
    bubbleAnimationDuration: 8,
    inputGainDb: 80,
    shadowOpacity: -5,
    shadowBlur: 190,
    shakeEasing: 'spring'
  });
  assert.equal(settings.doubleBlinkProbability, 100);
  assert.equal(settings.shakeStrength, 22);
  assert.equal(settings.shakeStrengthY, 12);
  assert.equal(settings.talkThreshold, 0);
  assert.equal(settings.mouthSmoothing, 0.5);
  assert.equal(settings.characterScale, 200);
  assert.equal(settings.inputSourceType, 'system');
  assert.equal(settings.bubbleStrokeOpacity, 0);
  assert.equal(settings.bubbleBackgroundOpacity, 100);
  assert.equal(settings.bubbleFontSize, 64);
  assert.equal(settings.bubbleScaleZ, 200);
  assert.equal(settings.bubbleAnimationDuration, 1.5);
  assert.equal(settings.inputGainDb, 15);
  assert.equal(settings.shadowOpacity, 0);
  assert.equal(settings.shadowBlur, 100);
  assert.equal(settings.shakeEasing, 'ease-out');
});

test('input gain converts decibels to a bounded linear multiplier', () => {
  assert.equal(inputGainLinear(0), 1);
  assert.ok(Math.abs(inputGainLinear(15) - 5.6234132519) < 0.000001);
  assert.ok(Math.abs(inputGainLinear(-15) - 0.177827941) < 0.000001);
  assert.equal(inputGainLinear(80), inputGainLinear(15));
});

test('transparent windows accept input only on the avatar unless controls or settings are visible', () => {
  const avatarRectangle = { left: 100, top: 80, right: 300, bottom: 400 };
  assert.equal(pointInRectangle({ x: 150, y: 120 }, avatarRectangle), true);
  assert.equal(pointInRectangle({ x: 99, y: 120 }, avatarRectangle), false);
  assert.equal(shouldWindowAcceptPointer({
    backgroundType: 'transparent', controlsVisible: false, dialogOpen: false,
    point: { x: 150, y: 120 }, avatarRectangle
  }), true);
  assert.equal(shouldWindowAcceptPointer({
    backgroundType: 'transparent', controlsVisible: false, dialogOpen: false,
    point: { x: 20, y: 20 }, avatarRectangle
  }), false);
  assert.equal(shouldWindowAcceptPointer({
    backgroundType: 'transparent', controlsVisible: true, dialogOpen: false,
    point: { x: 20, y: 20 }, avatarRectangle
  }), true);
  assert.equal(shouldWindowAcceptPointer({
    backgroundType: 'color', controlsVisible: false, dialogOpen: false,
    point: { x: 20, y: 20 }, avatarRectangle
  }), true);
  assert.equal(shouldWindowAcceptPointer({
    backgroundType: 'transparent', controlsVisible: false, dialogOpen: false,
    point: { x: 410, y: 120 }, avatarRectangle,
    bubbleEnabled: true, bubbleLocked: false,
    bubbleRectangle: { left: 400, top: 80, right: 520, bottom: 180 }
  }), true);
  assert.equal(shouldWindowAcceptPointer({
    backgroundType: 'transparent', controlsVisible: false, dialogOpen: false,
    point: { x: 410, y: 120 }, avatarRectangle,
    bubbleEnabled: true, bubbleLocked: true,
    bubbleRectangle: { left: 400, top: 80, right: 520, bottom: 180 }
  }), false);
  assert.equal(shouldWindowAcceptPointer({
    backgroundType: 'transparent', controlsVisible: false, dialogOpen: false,
    point: { x: 150, y: 120 }, avatarRectangle,
    bubbleEnabled: true, bubbleLocked: true,
    bubbleRectangle: { left: 120, top: 90, right: 220, bottom: 180 }
  }), false);
});

test('captions keep only the newest sentence and cap very long content', () => {
  assert.equal(latestCaptionSentence('第一句。第二句！'), '第二句！');
  assert.equal(latestCaptionSentence('Hello there. Next line?'), 'Next line?');
  assert.equal(latestCaptionSentence('短句'), '短句');
  assert.equal(latestCaptionSentence('字'.repeat(300)).length, 260);
});

test('streaming captions reject repetition hallucinations and finalize punctuation', () => {
  assert.equal(sanitizeTranscript('  你好   world  '), '你好 world');
  assert.equal(finalizeTranscript('今天直播开始'), '今天直播开始。');
  assert.equal(finalizeTranscript('stream is live'), 'stream is live.');
  assert.equal(transcriptLanguage('普通话优先'), 'zh');
  assert.equal(transcriptLanguage('English first'), 'en');
  assert.equal(isLikelyTranscriptHallucination('no no no no no no no no no'), true);
  assert.equal(sanitizeTranscript('no no no no no no no no no'), '');
});

test('live captions preserve recognizer punctuation and retire old complete clauses', () => {
  const chinese = formatCaptionForDisplay('今天我们继续测试实时字幕需要让很快的语音也能经常断句并且自动换行');
  assert.equal(chinese, '今天我们继续测试实时字幕需要让很快的语音也能经常断句并且自动换行');
  const english = formatCaptionForDisplay('one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen');
  assert.equal(english.includes(','), false);
  const long = `${'最早的一句，'.repeat(12)}最后需要保留的内容。`;
  const recent = recentCaptionWindow(long, 40);
  assert.equal(recent.includes('最后需要保留的内容。'), true);
  assert.ok(recent.length <= 40);
  assert.equal(recent.startsWith('…'), false);
  assert.equal(formatCaptionForDisplay('最终字幕', { final: true }).endsWith('。'), true);
});

test('caption window drops only a word cut in the middle', () => {
  const sentence = 'Never share the answer before the four members of the team have finished voting.';
  assert.equal(sentence.length, 80);
  assert.equal(formatCaptionForDisplay(`First round. ${sentence}`, { final: true }), sentence);
  assert.equal(recentCaptionWindow('Always answer now', 10), 'answer now');
  assert.equal(recentCaptionWindow('Always answer now', 9), 'now');
});

test('caption window preserves and counts spaces between retained clauses', () => {
  const intro = 'Good morning everyone welcome to the show and thank you for tuning in today.';
  assert.equal(formatCaptionForDisplay(`${intro} Hello there. Next line!`), 'Hello there.\nNext line!');
  assert.equal(recentCaptionWindow('Earlier. Hello. World.', 13), 'Hello. World.');
  assert.equal(recentCaptionWindow('Earlier. Hello. World.', 12), 'World.');
});

test('sentence correction accepts related rewrites and rejects unrelated hallucinations', () => {
  assert.equal(shouldAcceptTranscriptCorrection('今天我们测试中文识别', '今天我们来测试中文识别'), true);
  assert.equal(shouldAcceptTranscriptCorrection('hello everyone welcome back', 'hello everyone, welcome back'), true);
  assert.equal(shouldAcceptTranscriptCorrection('今天我们测试中文识别', 'no no no no no no no no'), false);
  assert.equal(shouldAcceptTranscriptCorrection('hello everyone welcome back', '完全不相关的中文内容'), false);
  assert.equal(shouldAcceptTranscriptCorrection(
    '多多元是真的那个大板蓝本的跟新浪',
    '我听说原神的大版本更新了'
  ), true);
  assert.equal(shouldAcceptTranscriptCorrection('今天我们测试中文识别', '今天今天我们再再再测试中文识别'), false);
  assert.equal(shouldAcceptTranscriptCorrection(
    '你好欢迎来到基金今天天的直播播我们真正正在检测设施中文文实时字母',
    '你好 歡迎來聊天天的直播我們這種在在此措施中文明時時這次模糊'
  ), false);
});

test('bubble colors preserve independent color and alpha controls', () => {
  assert.equal(hexToRgba('#ffffff', 30), 'rgba(255, 255, 255, 0.3)');
  assert.equal(hexToRgba('#087f76', 100), 'rgba(8, 127, 118, 1)');
  assert.equal(hexToRgba('invalid', -50), 'rgba(0, 0, 0, 0)');
});

test('mouth smoothing holds a talking mouth through a brief volume dip', () => {
  const common = {
    microphoneEnabled: true,
    level: 4,
    threshold: 12,
    smoothingSeconds: 0.2,
    lastAboveThresholdMilliseconds: 1000
  };
  assert.equal(shouldMouthBeOpen({ ...common, nowMilliseconds: 1199 }), true);
  assert.equal(shouldMouthBeOpen({ ...common, nowMilliseconds: 1200 }), false);
  assert.equal(shouldMouthBeOpen({ ...common, level: 20, nowMilliseconds: 4000 }), true);
  assert.equal(shouldMouthBeOpen({ ...common, microphoneEnabled: false, nowMilliseconds: 1001 }), false);
  assert.equal(shouldMouthBeOpen({ ...common, smoothingSeconds: 0, nowMilliseconds: 1000 }), false);
});

test('validation rejects reversed ranges and invalid probability', () => {
  const errors = validateSettings({
    ...DEFAULT_SETTINGS,
    blinkIntervalMin: 7,
    blinkIntervalMax: 3,
    doubleBlinkProbability: 101
  });
  assert.ok(errors.some((error) => error.includes('眨眼间隔')));
  assert.ok(errors.some((error) => error.includes('0–100')));
});

test('streaming English stays lowercase until final sentence formatting', () => {
  assert.equal(normalizeTranscriptCase('HELLO WORLD from ASR'), 'hello world from asr');
  assert.equal(normalizeTranscriptCase('HELLO WORLD. NEXT LINE', { final: true }),
    'Hello world. Next line');
});

test('sensitive vocabulary is filtered before caption output', () => {
  const vocabulary = [
    { word: '坏词', replacement: '【文明用语】' },
    { word: 'badword', replacement: '【真是的】' }
  ];
  assert.equal(filterSensitiveWords('这里有坏词和BADWORD。', vocabulary),
    '这里有【文明用语】和【真是的】。');
  assert.equal(filterSensitiveWords('我操这样对吗，这他妈不是来捣乱的吗？', [
    { word: '我操', replacement: '【我去】' },
    { word: '他妈', replacement: '【真是的】' }
  ]), '【我去】这样对吗，这【真是的】不是来捣乱的吗？');
  assert.equal(filterSensitiveWords('badwording should remain', ['badword']),
    'badwording should remain');
});

test('character mirror setting is normalized independently from bubble mirror', () => {
  const settings = normalizeSettings({ characterMirrored: true, bubbleMirrored: false });
  assert.equal(settings.characterMirrored, true);
  assert.equal(settings.bubbleMirrored, false);
});


test('compiled caption filters preserve rule order and do not retain match positions', () => {
  const rules = [
    { word: 'ＷＯＲＤ', replacement: 'next' },
    { word: 'word', replacement: 'ignored' },
    { word: 'next', replacement: '[done]' },
    { word: 'a+b', replacement: '[literal]' }
  ];
  const filter = createSensitiveWordFilter(rules);
  for (let i = 0; i < 4; i++) {
    assert.equal(filter('Word WORD wording a+b'), '[done] [done] wording [literal]');
    assert.equal(filter(''), '');
  }
  rules[0].replacement = 'edited';
  assert.equal(filter('word'), '[done]');
  assert.equal(createSensitiveWordFilter(rules)('word'), 'edited');
  assert.equal(createSensitiveWordFilter(['test'], 'changed')('test'), 'changed');
});

test('a shorter Latin token cannot suppress a separately listed longer word', () => {
  const filter = createSensitiveWordFilter(['abc', 'abcdef'], '[filtered]');
  assert.equal(filter('abc ABCDEF abcdefg'), '[filtered] [filtered] abcdefg');
  assert.equal(filter('abc_2'), 'abc_2');
});
