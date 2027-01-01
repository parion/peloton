import type { Frame, LiveState } from '../kernel/types.ts';
import { el, legacy } from '../kernel/legacy.ts';
import { drive, loop, still as calm } from './motion.ts';
import { ghost, pedal, rider } from './rider.ts';
import { distance } from './scene.ts';

/** The ride screen: a road with you in colour and your past rides as pale ghosts. */
type Rival = NonNullable<Frame['field']>[number];
const MID = 640, SPAN = 470, NEXT = 84, APART = 44, STRIP = 1280;

/** The road lies on top of a wheel far too big to see, and so does the meadow behind it. Turning the wheel moves everything on it along the curve. */
interface Wheel { x: number; y: number; r: number }
const ROAD: Wheel = { x: 820, y: 4726, r: 4200 }, HILL: Wheel = { x: 700, y: 5636, r: 5200 };
const high = (w: Wheel, x: number, up = 0) => w.y - Math.sqrt((w.r + up) ** 2 - (x - w.x) ** 2);
/** The edge of a wheel as a path, "up" pixels above it. */
const arc = (w: Wheel, up: number, from = -40, to = 1320) => `M${from} ${high(w, from, up).toFixed(1)}A${w.r + up} ${w.r + up} 0 0 1 ${to} ${high(w, to, up).toFixed(1)}`;
const land = (w: Wheel, up: number, fill: string) => `<path d="${arc(w, up)}V700H-40z" fill="${fill}"/>`;

const PINE = '<path d="M-4 -14h8V0h-8z" fill="#4A3A2C"/><path d="M0 -92C4 -80 11 -71 19 -64L11 -65C16 -54 22 -47 28 -41L17 -42C22 -30 27 -22 35 -14 12 -9 -12 -9 -35 -14 -27 -22 -22 -30 -17 -42L-28 -41C-22 -47 -16 -54 -11 -65L-19 -64C-11 -71 -4 -80 0 -92z" fill="#55744F"/><path d="M0 -92C4 -80 11 -71 19 -64L11 -65C16 -54 22 -47 28 -41L17 -42C22 -30 27 -22 35 -14 24 -11 13 -10 2 -10 9 -22 9 -32 4 -42 9 -52 8 -58 3 -66 5 -76 3 -84 0 -92z" fill="#37513B"/>';
const SAGE = '<path d="M-24 0C-27 -9 -19 -15 -12 -13 -11 -22 4 -25 8 -16 17 -19 26 -10 23 0z" fill="#7F8F62"/><path d="M4 0C8 -6 6 -11 8 -16 17 -19 26 -10 23 0z" fill="#66764D"/>';
const GRASS = '<path d="M0 0C-2 -7 -6 -11 -11 -13M0 0C0 -8 -1 -13 -2 -18M1 0C3 -7 6 -11 11 -14" fill="none" stroke="#A8A366" stroke-width="2.600" stroke-linecap="round"/>';
const ROCK = '<path d="M-14 0L-9 -9 3 -12 12 -6 15 0z" fill="#B98250"/><path d="M3 -12L12 -6 15 0H4z" fill="#99653A"/>';
/** [picture, place along the strip, pixels above the wheel's edge, size]. Front to back is last to first. */
type Thing = [string, number, number, number];
/** Trees on the ridge, then the ones in the meadow. One strip for both: turning a strip is the most expensive thing on this screen. */
const MEADOW: Thing[] = [[PINE, 90, -12, 0.42], [PINE, 130, -14, 0.55], [SAGE, 300, -14, 0.6], [PINE, 560, -13, 0.48], [PINE, 905, -12, 0.4], [PINE, 938, -14, 0.58], [PINE, 972, -13, 0.44], [SAGE, 1130, -14, 0.7],
  [PINE, 40, -42, 0.95], [SAGE, 175, -46, 1], [PINE, 335, -42, 0.72], [PINE, 385, -48, 0.9], [ROCK, 520, -48, 1], [SAGE, 655, -46, 0.8], [PINE, 770, -44, 1], [SAGE, 880, -48, 1.1], [PINE, 1045, -42, 0.66], [ROCK, 1120, -48, 0.7], [PINE, 1200, -48, 0.86]];
const VERGE: Thing[] = [[GRASS, 30, -62, 1.3], [ROCK, 150, -66, 0.8], [GRASS, 230, -58, 1], [SAGE, 400, -70, 1.1], [GRASS, 470, -60, 1.2], [GRASS, 610, -66, 1.4], [GRASS, 700, -58, 0.9], [ROCK, 860, -70, 1.1], [GRASS, 940, -60, 1.3], [SAGE, 1090, -68, 0.9], [GRASS, 1190, -62, 1.1]];

/** Things standing on a wheel. They repeat every STRIP pixels, so one turn of that length can run forever. */
function ring(w: Wheel, top: number, things: Thing[]): string {
  const put = ([pic, at, up, size]: Thing, n: number) => { const a = (at + n * STRIP - 60 - w.x) / w.r; return `<g transform="translate(${(w.x + (w.r + up) * Math.sin(a)).toFixed(1)} ${(w.y - (w.r + up) * Math.cos(a)).toFixed(1)}) rotate(${(a * 180 / Math.PI).toFixed(2)}) scale(${size})">${pic}</g>`; };
  return strip(w, top, [0, 1].map(n => things.map(t => put(t, n)).join('')).join(''));
}
/** top: where the picture starts. Every layer is cut as low as it can be, because see-through pixels cost the tablet as much as painted ones. */
const strip = (w: Wheel, top: number, body: string) => `<svg class="wheel" style="top:${top}px;height:${1000 - top}px;transform-origin:${w.x}px ${w.y - top}px" viewBox="0 ${top} 2640 ${1000 - top}">${body}</svg>`;
const roll = (e: Element, w: Wheel, px: number, ms: number) => loop(e, [{ transform: 'rotate(0rad)' }, { transform: `rotate(${(-px / w.r).toFixed(6)}rad)` }], ms);

interface Figure { box: HTMLElement; legs: ReturnType<typeof pedal> }
let you: Figure, ghosts = new Map<string, Figure>(), scenery: ReturnType<typeof drive>, shown = '', order: string[] = [], stage = '';

function figure(name: string, me: boolean): Figure {
  const box = document.createElement('div'); box.className = me ? 'rd me' : 'rd ghost';
  box.innerHTML = `<div class="body">${me ? rider() : ghost()}</div><div class="tag"><span></span></div>`;
  box.querySelector('span')!.textContent = name; el('#road').append(box);
  return { box, legs: pedal(box.querySelector<HTMLElement>('.body')!) };
}
const place = (f: Figure, x: number, down: number) => {
  f.box.style.transform = `translate(${x.toFixed(1)}px,${(high(ROAD, x) + down).toFixed(1)}px)`;
};

function build(): void {
  const road = el('#road'), still = (top: number, body: string) => `<svg class="land" style="top:${top}px;height:${616 - top}px" viewBox="0 ${top} 1280 ${616 - top}">${body}</svg>`;
  const dashes = strip(ROAD, 510, `<path d="${arc(ROAD, 0, -60, 2560)}" fill="none" stroke="#F2C14B" stroke-width="5" stroke-dasharray="46 34"/>`);
  road.innerHTML = still(430, land(HILL, 0, '#B7B276') + land(HILL, -8, '#9A9660') + land(HILL, -30, '#A8A366') + land(HILL, -39, '#8C8A55')) + ring(HILL, 380, MEADOW)
    + still(490, land(ROAD, 27, '#E9E3D2') + land(ROAD, 20, '#4A4D4E') + land(ROAD, -4, '#454849') + land(ROAD, -36, '#3E4142') + land(ROAD, -42, '#7B7A49') + land(ROAD, -50, '#6E6D42')) + dashes + ring(ROAD, 550, VERGE);
  const [meadow, marks, verge] = road.querySelectorAll('.wheel');
  scenery = drive([...distance(), roll(meadow!, HILL, STRIP, 21e3), roll(marks!, ROAD, 80, 400), roll(verge!, ROAD, STRIP, 5600)]);   // at 18 miles per hour
  you = figure('You', true); place(you, MID, 16);
}

/** Leaving the ride screen: nothing to animate. */
export function park(): void { if (you) { scenery.stop(); you.legs.stop(); ghosts.forEach(g => g.legs.stop()); } }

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
    place(f, x, -3); f.box.style.zIndex = String(900 - Math.round(Math.abs(x - MID))); f.box.classList.toggle('mute', !free); f.box.classList.toggle('far', far); if (far) f.legs.stop(); else f.legs.to(moving ? 80 : 0);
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

/** A pass: rows that changed places slide to their new one. */
function shuffle(): void {
  const rows = [...document.querySelectorAll<HTMLElement>('#board .pos')], now = rows.map(r => r.querySelector('b')!.textContent!);
  if (!calm) rows.forEach((r, i) => { const was = order.indexOf(now[i]!); if (was >= 0 && was !== i) r.animate([{ transform: `translateY(${(was - i) * 46}px)` }, { transform: 'none' }], { duration: 420, easing: 'cubic-bezier(.2,.8,.2,1)' }); });
  order = now;
}

const clock = (s: number) => { const t = Math.max(0, Math.round(s)), h = Math.floor(t / 3600), m = Math.floor(t / 60) % 60, x = String(t % 60).padStart(2, '0'); return h ? `${h}:${String(m).padStart(2, '0')}:${x}` : `${m}:${x}`; };
const text = (s: string, t: string) => { const e = el(s); if (e.textContent !== t) e.textContent = t; };

/** After every refresh. f is what the session or race wants to show, if there is one. */
export function drawRide(s: LiveState, f: Frame | undefined): void {
  const r = s.ride!, moving = s.live && !r.still && !r.paused, field = f?.field?.filter(x => !x.out) ?? [], st = r.step;
  if (!you) build();
  scenery.to(moving ? Math.round(s.mph) / 18 : 0); you.legs.to(moving ? s.c : 0); riders(field, moving);

  const [title, sub] = r.name.split(': '); text('#rTitle', title!); text('#rSub', sub ? sub[0]!.toUpperCase() + sub.slice(1) : '');
  const left = f?.left ?? (r.planned ? r.planned - r.t : undefined); text('#rTime', left === undefined ? '' : `${clock(left)} left`);
  el('#ride').classList.toggle('packed', !!f?.field?.length);
  if (f?.field?.length) { const b = board(field, f.score); if (b !== shown) { shown = b; el('#board').innerHTML = b; shuffle(); } }

  text('#dW', s.live ? String(s.w) : '\u2013'); el('#dW').classList.toggle('long', s.live && s.w > 999);
  text('#lW', r.ftp ? `watts ${legacy.powerZone(s.w, r.ftp)}` : 'watts');
  text('#dC', s.live ? String(s.c) : '\u2013'); text('#lC', st?.rpm ? `rpm, aim for ${st.rpm}` : 'rpm');
  text('#fMph', s.live ? s.mph.toFixed(1) : '\u2013'); text('#fMi', (r.m / 1609.34).toFixed(2)); text('#fT', clock(r.t)); text('#fA', String(Math.round(r.avgW))); text('#fK', String(Math.round(r.kj)));

  const [a, b] = !s.live ? ['Waiting for the bike sensors', s.error ?? ''] : r.paused ? ['Paused', 'Tap the play button to go on'] : r.still ? ['Pedal to start the clock', st ? `${st.cue}, ${st.target} watts` : '']
    : f ? [f.headline, f.detail] : st ? [`${st.cue}: hold ${st.target} watts`, `${clock(st.left)} left`] : r.planned ? ['Workout done', 'Ride on or end it'] : ['', ''];
  text('#cue b', a!); text('#cue span', b!); el('#cue').classList.toggle('none', !a);
  // The sign pops when there is something new to do, not every time its numbers change
  const k = !s.live ? 'lost' : r.paused ? 'paused' : r.still ? 'still' : f ? 'race' : st ? st.cue : a!; if (k !== stage) { stage = k; if (a && !calm) el('#cue>div').animate([{ transform: 'scale(.86)', opacity: 0 }, { transform: 'scale(1.03)', opacity: 1, offset: 0.6 }, { transform: 'none' }], { duration: 380, easing: 'ease-out' }); }
}
