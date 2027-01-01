import assert from 'node:assert/strict';
import test from 'node:test';
import { BONE, HIP, leg } from '../src/shell/legs.ts';

const TURNS = Array.from({ length: 48 }, (_, i) => leg(i / 48 * 2 * Math.PI));

test('thigh and shin keep their length all the way round', () => {
  for (const l of TURNS) {
    assert.ok(Math.abs(Math.hypot(l.knee[0] - HIP[0], l.knee[1] - HIP[1]) - BONE) < 1e-6);
    assert.ok(Math.abs(Math.hypot(l.ankle[0] - l.knee[0], l.ankle[1] - l.knee[1]) - BONE) < 1e-6);
  }
});
test('the knee bends forward, and no joint jumps between two pictures', () => {
  TURNS.forEach((l, i) => {
    const before = TURNS[(i + 47) % 48]!;
    assert.ok(l.knee[0] > (HIP[0] + l.ankle[0]) / 2);
    assert.ok(Math.abs(l.thigh - before.thigh) < 0.15 && Math.abs(l.shin - before.shin) < 0.15);
  });
});
