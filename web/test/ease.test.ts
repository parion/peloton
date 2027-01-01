import assert from 'node:assert/strict';
import test from 'node:test';
import { ease } from '../src/shell/ease.ts';

const ticks = (from: number, to: number) => { let n = 0, r = from; while (r !== to && n < 99) { r = ease(r, to); n++; } return n; };

test('rolls out to a full stop within four seconds, and picks up faster than that', () => {
  const stop = ticks(1.4, 0), go = ticks(0, 1.4);   // five ticks a second
  assert.ok(stop <= 20, `stop took ${stop}`); assert.ok(go < stop, `${go} against ${stop}`);
});
test('the home screen\'s pedals catch up, and stop, within a second', () => {
  const close = (from: number, to: number) => { let n = 0, r = from; while (r !== to && n < 99) { r = ease(r, to, true); n++; } return n; };
  assert.ok(close(0, 1.4) <= 4); assert.ok(close(1.4, 0) <= 4);
});
test('never overshoots', () => { assert.ok(ease(0, 1) < 1); assert.ok(ease(1, 0) > 0); assert.equal(ease(1, 1), 1); });
