import type { Frame, LiveState } from '../kernel/types.ts';
import { el, legacy } from '../kernel/legacy.ts';
import { GHOST, YOU, pedal, rider } from './rider.ts';

/** The ride screen: a road with you in colour and your past rides as pale ghosts. */
type Rival = NonNullable<Frame['field']>[number];
const MID = 640, SPAN = 470, NEXT = 84, APART = 44, still = matchMedia('(prefers-reduced-motion:reduce)').matches;
const MARKS = 'M60 616C360 530 780 512 1290 552';

/** Height of the road's middle line at x. Same curve as MARKS. */
const ROAD = (() => {
  const b = (t: number, a: number, c: number, d: number, e: number) => (1 - t) ** 3 * a + 3 * (1 - t) ** 2 * t * c + 3 * (1 - t) * t * t * d + t ** 3 * e;
  const pts = Array.from({ length: 101 }, (_, i) => [b(i / 100, 60, 360, 780, 1290), b(i / 100, 616, 530, 512, 552)] as const);
  return (x: number) => { const i = Math.max(1, pts.findIndex(p => p[0] >= x)), [a, c] = [pts[i - 1]!, pts[i]!]; return a[1] + (c[1] - a[1]) * (x - a[0]) / (c[0] - a[0]); };
})();

interface Figure { box: HTMLElement; rpm(n: number): void }
let you: Figure, ghosts = new Map<string, Figure>(), scenery: Animation[] = [], rate = -1, shown = '';

function figure(name: string, me: boolean): Figure {
  const box = document.createElement('div'); box.className = me ? 'rd me' : 'rd ghost';
  box.innerHTML = `<div class="body" style="transform:scale(${me ? 1.25 : 0.95})">${rider(me ? YOU : GHOST)}</div><div class="tag"><span></span></div>`;
  box.querySelector('span')!.textContent = name; el('#road').append(box);
  const f = { box, rpm: pedal(box, still) }; f.rpm(0); return f;
}
const place = (f: Figure, x: number, down: number) => { f.box.style.transform = `translate(${x.toFixed(1)}px,${(ROAD(x) + down).toFixed(1)}px)`; };

function build(): void {
  const pine = (s: number) => `<svg class="pine" viewBox="-30 -90 60 90"><g transform="scale(${s})"><path d="M0 -90L22 -48H13L30 -14H-30L-13 -48H-22z" fill="#4F6B4C"/><path d="M0 -90L22 -48H13L30 -14H4z" fill="#36503A"/><path d="M-4 -14h8V0h-8z" fill="#4A3A2C"/></g></svg>`;
  const road = el('#road');
  road.innerHTML = [0.95, 0.7, 0.85, 0.6, 0.9].map(pine).join('') + `<svg viewBox="0 0 1280 616"><path id="marks" d="${MARKS}" fill="none" stroke="#F2C14B" stroke-width="5" stroke-dasharray="46 34"/></svg>`;
  const loop = { duration: 24000, iterations: Infinity };
  road.querySelectorAll('.pine').forEach((p, i) => {
    const a = p.animate([{ transform: 'translateX(1320px)' }, { transform: 'translateX(-80px)' }], loop); a.currentTime = [1500, 6200, 11300, 15400, 20800][i]!; scenery.push(a);
  });
  scenery.push(el('#marks').animate([{ strokeDashoffset: '0' }, { strokeDashoffset: '80' }], { duration: 400, iterations: Infinity }));
  you = figure('You', true); place(you, MID, 14);
  speed(0);
}
function speed(mph: number): void { const r = still ? 0 : Math.round(mph / 2) / 9; if (r !== rate) { rate = r; scenery.forEach(a => a.updatePlaybackRate(r)); } }

/** Leaving the ride screen: nothing to animate. */
export function park(): void { if (you) { speed(0); you.rpm(0); ghosts.forEach(g => g.rpm(0)); } }

function riders(field: Rival[], moving: boolean): void {
  const near = field.map(r => Math.abs(r.gap)).sort((a, b) => a - b), reach = Math.max(40, Math.min(600, (near[Math.min(4, near.length - 1)] ?? 40) * 1.15)), labels = [MID];
  for (const [name, f] of ghosts) if (!field.some(r => r.name === name)) { f.box.remove(); ghosts.delete(name); }
  // Nobody rides inside you: the closest place is NEXT pixels away, so a pass is a clear move.
  const spot = new Map<Rival, number>();
  for (const side of [1, -1]) {
    let free = NEXT;   // riders close together still get a little room each
    for (const r of field.filter(r => (r.gap >= 0 ? 1 : -1) === side).sort((a, b) => Math.abs(a.gap) - Math.abs(b.gap))) {
      const d = Math.max(free, NEXT + Math.min(1, Math.abs(r.gap) / reach) * (SPAN - NEXT)); free = d + APART; spot.set(r, MID + side * d);
    }
  }
  // Nearest first, so those keep their name when names would overlap
  for (const r of [...field].sort((a, b) => Math.abs(a.gap) - Math.abs(b.gap))) {
    let f = ghosts.get(r.name); if (!f) ghosts.set(r.name, f = figure(r.name, false));
    const far = Math.abs(r.gap) > reach, x = spot.get(r)!, wide = 62 + r.name.length * 4.5, free = !far && labels.every(l => Math.abs(l - x) > (l === MID ? wide : wide + 30));
    if (free) labels.push(x);
    place(f, x, 2); f.box.style.zIndex = String(900 - Math.round(Math.abs(x - MID))); f.box.classList.toggle('mute', !free); f.box.classList.toggle('far', far); f.rpm(moving ? 80 : 0);
  }
  you.box.style.zIndex = '999';
}

const gap = (m: number) => { const a = Math.round(Math.abs(m)); return m >= 0 ? `+${a} m` : `${a} m back`; };
function board(field: Rival[], mine: number | undefined): string {
  const all = [{ name: '', gap: 0, score: mine }, ...field].sort((a, b) => (b.score ?? 0) - (a.score ?? 0) || b.gap - a.gap), me = all.findIndex(r => !r.name);
  const from = Math.max(0, Math.min(me - 2, all.length - 5)), rows = all.slice(from, from + 5), below = all.length - from - rows.length;
  const html = rows.map((r, i) => `<div class="pos${r.name ? '' : ' me'}"><i>${from + i + 1}</i><b>${r.name ? legacy.esc(r.name) : 'You'}</b><span>${r.score !== undefined ? `${r.score} pt${r.score === 1 ? '' : 's'}` : r.name ? gap(r.gap) : ''}</span></div>`).join('');
  return html + `<div id="rest">${[from && `${from} more ahead`, below && `${below} more behind`].filter(Boolean).join(', ')}</div>`;
}

const clock = (s: number) => { const t = Math.max(0, Math.round(s)), h = Math.floor(t / 3600), m = Math.floor(t / 60) % 60, x = String(t % 60).padStart(2, '0'); return h ? `${h}:${String(m).padStart(2, '0')}:${x}` : `${m}:${x}`; };
const text = (s: string, t: string) => { const e = el(s); if (e.textContent !== t) e.textContent = t; };

/** After every refresh. f is what the session or race wants to show, if there is one. */
export function drawRide(s: LiveState, f: Frame | undefined): void {
  const r = s.ride!, moving = s.live && !r.still && !r.paused, field = f?.field?.filter(x => !x.out) ?? [], st = r.step;
  if (!you) build();
  speed(moving ? s.mph : 0); you.rpm(moving ? s.c : 0); riders(field, moving);

  const [title, sub] = r.name.split(': '); text('#rTitle', title!); text('#rSub', sub ? sub[0]!.toUpperCase() + sub.slice(1) : '');
  const left = f?.left ?? (r.planned ? r.planned - r.t : undefined); text('#rTime', left === undefined ? '' : `${clock(left)} left`);
  el('#ride').classList.toggle('packed', !!f?.field?.length);
  if (f?.field?.length) { const b = board(field, f.score); if (b !== shown) { shown = b; el('#board').innerHTML = b; } }

  text('#dW', s.live ? String(s.w) : '\u2013'); el('#dW').classList.toggle('long', s.live && s.w > 999);
  text('#lW', r.ftp ? `watts ${legacy.powerZone(s.w, r.ftp)}` : 'watts');
  text('#dC', s.live ? String(s.c) : '\u2013'); text('#lC', st?.rpm ? `rpm, aim for ${st.rpm}` : 'rpm');
  text('#fMph', s.live ? s.mph.toFixed(1) : '\u2013'); text('#fMi', (r.m / 1609.34).toFixed(2)); text('#fT', clock(r.t)); text('#fA', String(Math.round(r.avgW))); text('#fK', String(Math.round(r.kj)));

  const [a, b] = !s.live ? ['Waiting for the bike sensors', s.error ?? ''] : r.paused ? ['Paused', 'Tap the play button to go on'] : r.still ? ['Pedal to start the clock', st ? `${st.cue}, ${st.target} watts` : '']
    : f ? [f.headline, f.detail] : st ? [`${st.cue}: hold ${st.target} watts`, `${clock(st.left)} left`] : r.planned ? ['Workout done', 'Ride on or end it'] : ['', ''];
  text('#cue b', a!); text('#cue span', b!); el('#cue').classList.toggle('none', !a);
}
