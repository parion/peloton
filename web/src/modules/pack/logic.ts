import type { Frame, Sample, Session } from '../../kernel/types.ts';
import { speed } from '../../kernel/physics.ts';

/** The ways a pack ride can be won. Each start draws one that differs from last time. */
export type Format = 'race' | 'elimination' | 'sprints' | 'handicap' | 'baseline';
export const FORMATS: Record<Format, { name: string; rule: string }> = {
  race: { name: 'Straight race', rule: 'Farthest when the clock runs out wins.' },
  elimination: { name: 'Last one standing', rule: 'The last rider drops out at every cut. You can be saved once.' },
  sprints: { name: 'Sprint points', rule: 'Four 30-second sprints score 5, 3, 2 and 1. Most points wins.' },
  handicap: { name: 'Handicap', rule: 'Weak days get a head start and strong days start behind, so it stays close to the end.' },
  baseline: { name: 'First ride', rule: 'No pack yet. This ride becomes the first one you have to beat.' },
};

/** head: metres this rival starts ahead (+) or behind (-). track: metres after each second. */
export interface Rival { name: string; track: number[]; head: number }
export interface PackCfg { secs: number; format: Format; mass: number; rivals: Rival[]; cuts: number[]; sprints: number[] }
export interface Event { t: number; text: string; kind: 'good' | 'bad' | 'mark' }
export interface PackState { t: number; m: number; recent: number[]; place: number; out: number[]; saved: boolean; dropped: number; points: number[]; event: Event | null }

export const SPRINT = 30;
const POINTS = [5, 3, 2, 1];
const ORD = ['th', 'st', 'nd', 'rd'];
export const nth = (n: number) => n + (ORD[n % 100 > 10 && n % 100 < 14 ? 0 : n % 10] ?? 'th');
const clock = (s: number) => `${Math.floor(s / 60)}:${String(Math.floor(s % 60)).padStart(2, '0')}`;

/** Where a rival is after t seconds. */
export const at = (r: Rival, t: number) => r.head + (t > 0 ? r.track[Math.min(t, r.track.length) - 1] ?? 0 : 0);

/** Index 0 is you, 1.. are the rivals. Best first. Ties go to you. */
function order(s: PackState, cfg: PackCfg): number[] {
  const t = Math.min(s.t, cfg.secs), pos = (i: number) => i ? at(cfg.rivals[i - 1]!, t) : s.m, gone = (i: number) => { const k = s.out.indexOf(i); return k < 0 ? Infinity : k; };
  return [0, ...cfg.rivals.map((_, i) => i + 1)].sort((a, b) =>
    (cfg.format === 'elimination' ? cmp(gone(b), gone(a)) : cfg.format === 'sprints' ? s.points[b]! - s.points[a]! : 0) || pos(b) - pos(a) || a - b);
}
const cmp = (a: number, b: number) => a === b ? 0 : a > b ? 1 : -1;

export const pack: Session<PackCfg, PackState> = {
  version: 1,
  init: cfg => { const s: PackState = { t: 0, m: 0, recent: [0], place: 0, out: [], saved: false, dropped: 0, points: [0, ...cfg.rivals.map(() => 0)], event: null }; return { ...s, place: order(s, cfg).indexOf(0) + 1 }; },

  step(prev, x: Sample, cfg) {
    if (prev.t >= cfg.secs) return prev;
    const t = prev.t + 1, m = prev.m + speed(x.w, cfg.mass), s: PackState = { ...prev, t, m, recent: [...prev.recent.slice(-SPRINT), m] };
    const say = (text: string, kind: Event['kind']) => { s.event = { t, text, kind }; };

    if (cfg.format === 'sprints') {
      if (cfg.sprints.includes(t + 15)) say('Sprint in 15 seconds', 'mark');
      if (cfg.sprints.includes(t)) say('Sprint! 30 seconds, all you have', 'mark');
      if (cfg.sprints.includes(t - SPRINT)) {
        const gain = [m - s.recent[0]!, ...cfg.rivals.map(r => at(r, t) - at(r, t - SPRINT))], rank = gain.map((_, i) => i).sort((a, b) => gain[b]! - gain[a]! || a - b);
        s.points = s.points.map((p, i) => p + (POINTS[rank.indexOf(i)] ?? 0));
        const mine = POINTS[rank.indexOf(0)] ?? 0; say(mine ? `${nth(rank.indexOf(0) + 1)} in the sprint, ${mine} point${mine > 1 ? 's' : ''}` : 'No points in that sprint', mine ? 'good' : 'bad');
      }
    }
    if (cfg.format === 'elimination') {
      if (cfg.cuts.includes(t + 20)) say('Cut in 20 seconds', 'mark');
      if (cfg.cuts.includes(t)) {
        const riding = order(s, cfg).filter(i => !s.out.includes(i)), last = riding[riding.length - 1]!;
        if (riding.length > 1) {
          if (last === 0 && !s.saved) { s.saved = true; say('You were last. Saved once, not twice', 'bad'); }
          else { s.out = [...s.out, last]; if (last === 0) { s.dropped = t; say('You are out. Ride on for the distance', 'bad'); } else say(`${cfg.rivals[last - 1]!.name} is out`, 'good'); }
        }
      }
    }
    s.place = order(s, cfg).indexOf(0) + 1;
    if (t === cfg.secs) say(cfg.rivals.length ? `${nth(s.place)} of ${cfg.rivals.length + 1}` : 'Baseline set', s.place === 1 ? 'good' : 'mark');
    else if (s.place < prev.place && t > 20 && s.event?.t !== t && cfg.format !== 'sprints' && !s.out.includes(0)) {
      const passed = order(s, cfg)[s.place]; if (passed) say(`Passed ${cfg.rivals[passed - 1]!.name}`, 'good');
    }
    return s;
  },

  frame(s, cfg): Frame {
    const n = cfg.rivals.length + 1, done = s.t >= cfg.secs, left = cfg.secs - s.t, t = Math.min(s.t, cfg.secs), fresh = s.event && s.t - s.event.t < 5 ? s.event : null;
    const sound = s.event ? { id: s.event.t + s.event.text, kind: s.event.kind } : undefined;
    if (cfg.format === 'baseline') {
      const p = s.t / cfg.secs;
      return { headline: done ? 'Baseline set' : p < 0.25 ? 'Settle in, easy' : p < 0.8 ? 'Find a pace you could hold for an hour' : 'Last stretch, empty the tank', detail: done ? 'Next time you have someone to race' : `${(s.m / 1609.34).toFixed(1)} miles so far`, left, hud: { value: clock(left), label: 'left' }, ...(sound && { sound }) };
    }
    const field = cfg.rivals.map((r, i) => ({ name: r.name, gap: at(r, t) - s.m, out: s.out.includes(i + 1), ...(cfg.format === 'sprints' && { score: s.points[i + 1]! }) }));
    const ahead = field.filter(f => !f.out && f.gap > 0).sort((a, b) => a.gap - b.gap)[0], behind = field.filter(f => !f.out && f.gap <= 0).sort((a, b) => b.gap - a.gap)[0];
    const chase = ahead ? `${ahead.name} is ${Math.round(ahead.gap)} m ahead` : behind ? `${behind.name} is ${Math.round(-behind.gap)} m behind` : 'Nobody left to chase';
    const next = cfg.format === 'elimination' ? cfg.cuts.find(c => c > s.t) : cfg.format === 'sprints' ? cfg.sprints.find(c => c > s.t) : undefined;
    const soon = next ? `${cfg.format === 'sprints' ? 'sprint' : 'cut'} in ${clock(next - s.t)}` : '';
    const sprinting = cfg.format === 'sprints' ? cfg.sprints.find(c => s.t >= c && s.t < c + SPRINT) : undefined;
    return {
      headline: done ? `${nth(s.place)} of ${n}. Ride on or end it` : sprinting !== undefined ? `Sprint! ${sprinting + SPRINT - s.t}` : fresh ? fresh.text : s.out.includes(0) ? 'Riding for distance' : `${nth(s.place)} of ${n}`,
      detail: done ? FORMATS[cfg.format].name : [cfg.format === 'sprints' ? `${s.points[0]} point${s.points[0] === 1 ? '' : 's'}` : chase, soon].filter(Boolean).join(', '),
      left, field, ...(cfg.format === 'sprints' && { score: s.points[0]! }), hud: { value: `${s.place}/${n}`, label: ahead && !done ? `${Math.round(ahead.gap)} m to next` : 'place' }, ...(sound && { sound }),
    };
  },

  result(s, cfg) {
    const n = cfg.rivals.length + 1, name = FORMATS[cfg.format].name;
    if (s.t < cfg.secs) return [`${name}: stopped at ${clock(s.t)} of ${clock(cfg.secs)}`];
    if (cfg.format === 'baseline') return ['Baseline set'];
    const close = cfg.rivals.map(r => ({ name: r.name, gap: s.m - at(r, cfg.secs) })).sort((a, b) => Math.abs(a.gap) - Math.abs(b.gap))[0]!;
    return [`${nth(s.place)} of ${n}, ${name.toLowerCase()}`, ...(cfg.format === 'sprints' ? [`${s.points[0]} sprint point${s.points[0] === 1 ? '' : 's'}`] : []),
      `${Math.round(Math.abs(close.gap))} m ${close.gap >= 0 ? 'ahead of' : 'behind'} ${close.name}`, ...(s.dropped ? [`Out at ${clock(s.dropped)}`] : [])];
  },
};
