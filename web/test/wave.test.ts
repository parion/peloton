import test from 'node:test';
import assert from 'node:assert/strict';
import { bend, clock, wavePath } from '../src/shell/wave.ts';

test('the song line stays inside its box from start to end', () => {
  for (const p of [-1, 0, 0.01, 0.5, 0.99, 1, 2]) {
    const b = bend(p, 248), xs = (b.done + b.rest).match(/-?\d+(\.\d+)?/g)!.map(Number);
    assert.ok(b.x >= 9 && b.x <= 239, `dot at ${b.x}`); assert.ok(xs.every(n => n >= 0 && n <= 248), b.rest);
  }
});
test('the wave has no seam where it repeats', () => {
  const ys = wavePath(2560).match(/[ML]\d+ ([\d.]+)/g)!.map(s => +s.split(' ')[1]!);
  assert.equal(ys[0], ys[160]); assert.equal(ys[1], ys[161]); assert.ok(ys.every(y => y >= 3 && y <= 31));
});
test('song times', () => { assert.equal(clock(0), '0:00'); assert.equal(clock(61.2), '1:01'); assert.equal(clock(3661), '1:01:01'); });
