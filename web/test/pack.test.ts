import test from 'node:test';
import assert from 'node:assert/strict';
import { Runner } from '../src/kernel/runner.ts';
import { random } from '../src/kernel/random.ts';
import { at, nth, pack, type PackCfg } from '../src/modules/pack/logic.ts';
import { DRAW, candidates, choose, dayName, drawFormat, plan } from '../src/modules/pack/plan.ts';
import type { RideDoc } from '../src/kernel/types.ts';

const NOW = new Date(2027, 0, 20, 18).getTime(), DAY = 864e5, rider = { id: 'r1', name: 'G', ftp: 200, kg: 80, hrMax: 190 };
function ride(daysAgo: number, watts: number, secs = 1300, extra: Partial<RideDoc> = {}): RideDoc {
  const rnd = random(daysAgo * 1000 + watts), w = Array.from({ length: secs }, () => Math.round(watts + (rnd() - 0.5) * 60));
  return { id: NOW - daysAgo * DAY, name: 'x', user: 'r1', t: secs, m: watts * secs / 20, kj: 0, kg: 80, ftp: 200, avgW: watts, maxW: watts, avgC: 85, avgHr: 0, maxHr: 0, kcal: 0, w, c: w.map(() => 85), r: w.map(() => 40), h: w.map(() => 0), ...extra };
}
const many = [1, 2, 4, 9, 16, 25, 30, 40, 60, 90, 120].map((d, i) => ride(d, 130 + i * 7));
const run = (cfg: PackCfg, w: number[]) => { const r = new Runner(pack, cfg); r.feed({ w, c: [], r: [], h: [] }); return r; };
const flat = (w: number, n: number) => Array(n).fill(w) as number[];

test('replaying in one go equals riding second by second, in every format', () => {
  for (const f of DRAW) {
    const cfg = plan(many, rider, 600, f, NOW), w = ride(0, 170, 700).w, whole = run(JSON.parse(JSON.stringify(cfg)), w), live = new Runner(pack, cfg);
    for (const x of w) { live.feed({ w: [x], c: [], r: [], h: [] }); live.frame(); }
    assert.deepEqual(live.state, whole.state); assert.equal(live.state.t, 600);
  }
});

test('step leaves the state it was given alone', () => {
  for (const f of DRAW) { const cfg = plan(many, rider, 600, f, NOW); let s = pack.init(cfg); for (const w of ride(0, 170, 600).w) { const copy = JSON.stringify(s), next = pack.step(s, { w, c: 0, r: 0, h: 0 }, cfg); assert.equal(JSON.stringify(s), copy); s = next; } }
});

test('a hard ride wins and a soft one comes last', () => {
  for (const f of ['race', 'elimination', 'sprints'] as const) {
    const cfg = plan(many, rider, 600, f, NOW), n = cfg.rivals.length + 1;
    assert.equal(run(cfg, flat(400, 600)).state.place, 1, f);
    assert.equal(run(cfg, flat(50, 600)).state.place, n, f);
  }
});

test('elimination saves you once, then drops you', () => {
  const s = run(plan(many, rider, 600, 'elimination', NOW), flat(50, 600)).state;
  assert.equal(s.saved, true); assert.ok(s.dropped > 0); assert.equal(s.out[0], 0);
  const win = run(plan(many, rider, 600, 'elimination', NOW), flat(400, 600)).state;
  assert.equal(win.out.length, 8); assert.ok(!win.out.includes(0));
});

test('sprints hand out all points and fit inside the ride', () => {
  for (let i = 0; i < 200; i++) for (const secs of [600, 1200, 1800]) {
    const c = plan(many.slice(0, 1).map(r => ride(1, 150, 1800)), rider, secs, 'sprints', NOW + i * 7919);
    c.sprints.forEach((s, k) => assert.ok(s >= 60 && s + 30 < secs && (!k || s >= c.sprints[k - 1]! + 45), `${secs} ${c.sprints}`));
  }
  assert.equal(run(plan(many, rider, 600, 'sprints', NOW), flat(150, 600)).state.points.reduce((a, b) => a + b, 0), 44);
});

test('handicap finishes close to your recent form', () => {
  const cfg = plan(many, rider, 600, 'handicap', NOW), ends = cfg.rivals.map(r => at(r, 600));
  assert.ok((Math.max(...ends) - Math.min(...ends)) / Math.max(...ends) < 0.08);
  const typical = many.slice(0, 3).map(r => run(cfg, r.w.slice(0, 600)).state.place);
  assert.ok(typical.some(p => p > 1 && p < 9), String(typical));
});

test('pack: best, last and a spread, never the same ride twice; shadows fill small ones', () => {
  const p = choose(many, 600, NOW), names = p.map(r => r.name);
  assert.equal(p.length, 8); assert.ok(names.includes('Best day') && names.includes('Last ride') && names.includes('A month ago')); assert.equal(new Set(names).size, 8);
  const one = choose([ride(1, 150)], 600, NOW); assert.equal(one.length, 5); assert.equal(one[0]!.name, 'Last ride, your best');
  assert.equal(new Set(choose([ride(3, 150), ride(3.01, 160), ride(3.02, 140), ride(3.03, 155)], 600, NOW).map(r => r.name)).size, 5);
});

test('no history gives a baseline ride', () => { const c = plan([], rider, 600, 'race', NOW); assert.equal(c.format, 'baseline'); assert.deepEqual(run(c, flat(100, 600)).result(), ['Baseline set']); });

test('candidates: only this rider, long enough, no pretend rides', () => {
  const all = [ride(1, 100), ride(2, 100, 500), ride(3, 100, 1300, { user: 'r2' }), ride(4, 100, 1300, { sim: true })];
  assert.deepEqual(candidates(all, 'r1', 600).map(r => r.id), [all[0]!.id]);
  assert.ok(candidates(Array.from({ length: 300 }, (_, i) => ride(i, 100 + i % 50, 610)), 'r1', 600).length <= 30);
});

test('the format always changes', () => { for (const last of DRAW) for (let i = 0; i < 100; i++) assert.notEqual(drawFormat(last, i), last); });
test('names', () => { assert.deepEqual([1, 2, 3, 4, 11, 12, 13, 21, 22].map(nth), ['1st', '2nd', '3rd', '4th', '11th', '12th', '13th', '21st', '22nd']); assert.equal(dayName(NOW - DAY, NOW), 'Yesterday'); assert.equal(dayName(NOW - 30 * DAY, NOW), 'Dec 21'); });
test('a saved config stays small', () => { assert.ok(JSON.stringify(plan(many.map((_, i) => ride(i + 1, 150, 1800)), rider, 1800, 'race', NOW)).length < 200_000); });
