import test from 'node:test';
import assert from 'node:assert/strict';
import { downsampleAudio } from '../src/logic.mjs';

for (const rate of [16000, 48000]) {
  test(`worker transfer keeps the ${rate} Hz pre-roll and capture intact`, () => {
    const samples = new Float32Array(96).fill(0.25);
    const audio = downsampleAudio(samples, rate);
    const received = structuredClone(audio, { transfer: [audio.buffer] });
    assert.equal(received.length, 96 * 16000 / rate);
    assert.ok(received.every(value => value === 0.25));
    assert.equal(samples.length, 96);
    assert.ok(samples.every(value => value === 0.25));
  });
}
