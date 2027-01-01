import { test } from 'node:test';
import assert from 'node:assert/strict';
import { advice, dateOf, dayOf, mark, streak } from '../src/shell/streak.ts';

const T = dayOf(new Date(2027, 0, 15, 9).getTime());   // a Friday
const days = (...ago: number[]) => ago.map(a => T - a);
test('two rest days in a row are fine, three end it', () => {
  assert.equal(streak(days(0, 3, 6), T).n, 3);
  assert.equal(streak(days(0, 4, 5), T).n, 1);
  assert.equal(streak(days(3, 4), T).n, 2);
  assert.equal(streak(days(4, 5), T).n, 0);
  assert.equal(streak([], T).n, 0);
});
test('only days count, not rides, and the best one is kept', () => {
  const s = streak([...days(0, 0, 1), ...days(20, 21, 22, 23)], T); assert.equal(s.n, 2); assert.equal(s.best, 4); assert.equal(s.goal, 3); assert.ok(s.today);
});
test('rest days left', () => { assert.equal(streak(days(0), T).rest, 2); assert.equal(streak(days(1), T).rest, 2); assert.equal(streak(days(2), T).rest, 1); assert.equal(streak(days(3), T).rest, 0); });
test('what to do next', () => {
  const a = (...d: number[]) => advice(streak(days(...d), T), T);
  assert.equal(a(), 'Ride today and it starts.');
  assert.equal(a(0), 'Done for today. Next ride by Monday.');
  assert.equal(a(2), 'Rest if you need it. Ride by tomorrow to keep it going.');
  assert.equal(a(3), 'Ride today to keep it going.');
  assert.equal(a(9, 10), 'Your best is 2. Ride today and start the next one.');
});
test('calendar marks join up inside a streak and nowhere else', () => {
  const r = new Set(days(1, 4, 9)), s = streak([...r], T), m = (ago: number) => mark(T - ago, r, s, T);
  assert.deepEqual(m(4), { mark: 'ride', left: false, right: true });
  assert.deepEqual(m(3), { mark: 'rest', left: true, right: true });
  assert.deepEqual(m(1), { mark: 'ride', left: true, right: false });
  assert.deepEqual(m(9), { mark: 'ride', left: false, right: false });
  assert.equal(m(7).mark, ''); assert.equal(m(0).mark, ''); assert.equal(m(-2).mark, 'by');
});
test('the clock change does not move a day', () => { for (let d = T; d < T + 400; d++) assert.equal(dayOf(dateOf(d).getTime()), d); });
