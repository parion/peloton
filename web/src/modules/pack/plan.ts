import type { RideDoc, RideSummary, Rider } from '../../kernel/types.ts';
import { track } from '../../kernel/physics.ts';
import { random } from '../../kernel/random.ts';
import { SPRINT, type Format, type PackCfg, type Rival } from './logic.ts';

export const DRAW: Format[] = ['race', 'elimination', 'sprints', 'handicap'];
const MAX = 8, MIN = 5, DAY = 864e5;

/** Rides to consider: long enough, really ridden by this rider. The newest 20 and the 10 strongest, so loading stays quick. */
export function candidates(all: RideSummary[], rider: string, secs: number): RideSummary[] {
  const ok = all.filter(r => r.user === rider && !r.sim && r.t >= secs);
  return [...new Set([...[...ok].sort((a, b) => b.id - a.id).slice(0, 20), ...[...ok].sort((a, b) => b.m / b.t - a.m / a.t).slice(0, 10)])];
}

export function dayName(id: number, now: number): string {
  const midnight = (t: number) => { const d = new Date(t); return new Date(d.getFullYear(), d.getMonth(), d.getDate()).getTime(); };
  const days = Math.round((midnight(now) - midnight(id)) / DAY), d = new Date(id);
  return days <= 0 ? 'Earlier today' : days === 1 ? 'Yesterday' : days < 7 ? d.toLocaleDateString('en-US', { weekday: 'long' }) : d.toLocaleDateString('en-US', { month: 'short', day: 'numeric', ...(days > 300 && { year: 'numeric' }) });
}

/** Best day, last ride, one from about a month ago, then an even spread from strong to weak. Shadows of a middling ride fill a small pack. */
export function choose(docs: RideDoc[], secs: number, now: number): Rival[] {
  const rides = docs.map(d => ({ id: d.id, track: track(d, secs) })).filter(r => r.track.length === secs).sort((a, b) => b.track[secs - 1]! - a.track[secs - 1]!);
  if (!rides.length) return [];
  const pick = new Map<number, string>(), latest = rides.reduce((a, r) => r.id > a.id ? r : a);
  pick.set(rides[0]!.id, rides[0] === latest ? 'Last ride, your best' : 'Best day');
  if (!pick.has(latest.id)) pick.set(latest.id, 'Last ride');
  const month = rides.filter(r => !pick.has(r.id) && now - r.id > 21 * DAY && now - r.id < 45 * DAY)[0]; if (month) pick.set(month.id, 'A month ago');
  const rest = rides.filter(r => !pick.has(r.id)), want = Math.min(MAX - pick.size, rest.length);
  for (let i = 0; i < want; i++) { const r = rest[want === 1 ? rest.length >> 1 : Math.round(i * (rest.length - 1) / (want - 1))]!; pick.set(r.id, dayName(r.id, now)); }
  const out: Rival[] = rides.filter(r => pick.has(r.id)).map(r => ({ name: pick.get(r.id)!, track: r.track, head: 0 }));
  const used = new Map<string, number>();
  for (const r of out) { const k = (used.get(r.name) ?? 0) + 1; used.set(r.name, k); if (k > 1) r.name += ` (${k})`; }
  const middle = rides[rides.length >> 1]!;
  for (const f of [0.97, 1.03, 0.94, 1.06]) { if (out.length >= MIN) break; out.push({ name: `Shadow ${f > 1 ? '+' : '\u2212'}${Math.round(Math.abs(f - 1) * 100)}%`, track: middle.track.map(v => Math.round(v * f * 10) / 10), head: 0 }); }
  return out;
}

/** last: the format ridden last time, so the next one is different. */
export function drawFormat(last: string, seed: number): Format { const d = DRAW.filter(f => f !== last); return d[Math.floor(random(seed)() * d.length)]!; }

export function plan(docs: RideDoc[], rider: Rider, secs: number, format: Format, now: number): PackCfg {
  const rivals = choose(docs, secs, now), rnd = random(now), cfg: PackCfg = { secs, format: rivals.length ? format : 'baseline', mass: rider.kg + 9, rivals, cuts: [], sprints: [] };
  if (cfg.format === 'elimination') for (let i = 1; i <= rivals.length; i++) cfg.cuts.push(Math.round(secs * (0.15 + 0.8 * i / rivals.length)));
  if (cfg.format === 'sprints') for (let i = 0; i < 4; i++) { const slot = (secs - 120) / 4; cfg.sprints.push(Math.round(90 + i * slot + rnd() * (slot - SPRINT - 30))); }
  if (cfg.format === 'handicap') {
    // Expected distance: the average of the three newest rides. Rivals finish spread from 4% short of it to 3% past it.
    const recent = [...docs].sort((a, b) => b.id - a.id).map(d => track(d, secs)).filter(t => t.length === secs).slice(0, 3), mid = recent.reduce((a, t) => a + t[secs - 1]!, 0) / recent.length;
    const goal = rivals.map((_, i) => mid * (0.96 + 0.07 * (rivals.length > 1 ? i / (rivals.length - 1) : 0.5)));
    for (let i = goal.length - 1; i > 0; i--) { const j = Math.floor(rnd() * (i + 1)); [goal[i], goal[j]] = [goal[j]!, goal[i]!]; }   // any day can be the dangerous one
    rivals.forEach((r, i) => { r.head = Math.round(goal[i]! - r.track[secs - 1]!); });
  }
  return cfg;
}
