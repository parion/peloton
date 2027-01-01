import type { RideSummary } from '../kernel/types.ts';
import { el, esc, legacy } from '../kernel/legacy.ts';
import { icon } from './icons.ts';
import { still } from './motion.ts';
import { advice, dateOf, dayOf, mark, REST, streak } from './streak.ts';

/** The streak screen: how long it is, what keeps it alive, and a month of days ridden. */
let month = 0;   // 0 is this one, -1 the one before
const now = () => dayOf(Date.now());
const ridden = (rides: RideSummary[]) => rides.map(r => dayOf(r.id));
export const count = (user: string) => streak(ridden(legacy.ridesOf(user)), now()).n;

/** The big flame: three tongues inside each other. They lick at different speeds while the streak is alive. */
const FLAME = `<svg class="fire" viewBox="0 0 96 112" aria-hidden="true"><path d="M50 4C53 24 86 38 86 70A38 38 0 0 1 10 70C10 56 16 46 24 38 25 48 30 54 36 56 36 36 38 18 50 4z"/><path d="M50 38C52 52 72 58 72 78A24 24 0 0 1 24 78C24 70 27 64 32 59 34 66 38 69 42 70 41 58 43 47 50 38z"/><path d="M49 66C50 74 61 78 61 89A13 13 0 0 1 35 89C35 84 37 81 40 78 41 81 43 83 45 83 45 77 46 71 49 66z"/></svg>`;

/** The button on the home screen. */
export function badge(): string {
  const t = now(), s = streak(ridden(legacy.rides()), t), last = !!s.n && !s.today && s.by === t;
  return `<button class="press${s.n ? ' on' : ''}" data-os="streak">${icon('flame')}<b>${s.n || 'Start a streak'}</b>${s.n ? `<span>day streak${last ? ', ride today to keep it' : ''}</span>` : ''}</button>`;
}

function grid(rides: RideSummary[], t: number): string {
  const d = new Date(), first = new Date(d.getFullYear(), d.getMonth() + month, 1, 12), y = first.getFullYear(), m = first.getMonth(), len = new Date(y, m + 1, 0).getDate(), a = dayOf(first.getTime());
  const set = new Set(ridden(rides)), s = streak([...set], t), cells: string[] = [];
  let n = 0;
  for (let i = -first.getDay(); i < len; i++) {   // the first week starts in the month before
    const day = a + i, k = mark(day, set, s, t), name = dateOf(day).toLocaleDateString('en-US', { weekday: 'long', month: 'long', day: 'numeric' }); if (k.mark === 'ride' && i >= 0) n++;
    const cls = [k.mark === 'ride' ? 'rode' : k.mark, k.left ? 'l' : '', k.right ? 'r' : '', day === t ? 'td' : '', day > t ? 'next' : '', i < 0 ? 'past' : ''].filter(Boolean).join(' ');
    cells.push(k.mark === 'ride' ? `<button class="${cls}" style="--i:${n}" data-day="${day}" aria-label="${name}, ridden"><b>${dateOf(day).getDate()}</b></button>` : `<div class="${cls}"${k.mark === 'by' ? ` aria-label="${name}, ride by this day"` : ''}><b>${dateOf(day).getDate()}</b></div>`);
  }
  const oldest = Math.min(t, ...set), more = a > oldest;
  return `<div class="calbar"><button class="press" data-month="-1" aria-label="Month before"${more ? '' : ' disabled'}>${icon('back')}</button><div><h2>${first.toLocaleDateString('en-US', { month: 'long', year: 'numeric' })}</h2><span>${n ? `${n} day${n > 1 ? 's' : ''} ridden` : 'No rides yet'}</span></div><button class="press fwd" data-month="1" aria-label="Month after"${month < 0 ? '' : ' disabled'}>${icon('back')}</button></div>
    <div class="days head">${['S', 'M', 'T', 'W', 'T', 'F', 'S'].map(x => `<span>${x}</span>`).join('')}</div><div class="days">${cells.join('')}</div>`;
}

export function draw(): void {
  const rides = legacy.rides(), t = now(), s = streak(ridden(rides), t), part = Math.round((s.n - s.before) / (s.goal - s.before) * 100);
  el('#streak').innerHTML = `<section class="flame${s.n ? ' on' : ''}">${FLAME}<strong>${s.n}</strong><b>day streak</b><p>${esc(advice(s, t))}</p>
      <div class="goal"><div><span>Next: ${s.goal} days</span><span>${s.goal - s.n} to go</span></div><i><u style="width:${s.n ? Math.max(6, part) : 0}%"></u></i></div>
      <div class="facts"><div><b>${s.best}</b><span>best streak</span></div><div><b>${new Set(ridden(rides)).size}</b><span>days ridden</span></div><div><b class="rests" aria-label="${s.rest} rest days left">${Array.from({ length: REST }, (_, i) => `<i${i < s.rest ? ' class="on"' : ''}></i>`).join('')}</b><span>rest days</span></div></div></section>
    <section class="month">${grid(rides, t)}</section>`;
}
export function open(): void { month = 0; draw(); legacy.show('streak'); }

document.addEventListener('click', e => {
  const t = (e.target as Element).closest<HTMLElement>('[data-month],[data-day]'); if (!t) return;
  if (t.dataset.month) { const by = +t.dataset.month; month = Math.min(0, month + by); draw();
    if (!still) document.querySelectorAll('#streak .days:not(.head),#streak .calbar h2').forEach(e => e.animate([{ transform: `translateX(${by * 36}px)`, opacity: 0 }, { transform: 'none', opacity: 1 }], { duration: 280, easing: 'cubic-bezier(.2,.8,.2,1)' }));
    return; }
  const day = +t.dataset.day!, r = legacy.rides().filter(x => dayOf(x.id) === day); if (r.length === 1) { legacy.openRide(r[0]!.id); return; }
  legacy.sheet(`<h2>${dateOf(day).toLocaleDateString('en-US', { weekday: 'long', month: 'long', day: 'numeric' })}</h2>${r.map(x => `<button class="ride press" data-ride="${x.id}"><div><b>${esc(x.name)}</b><span>${new Date(x.id).toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' })}</span></div><div>${Math.round(x.t / 60)}<span>min</span></div><div>${Math.round(x.avgW)}<span>avg watts</span></div></button>`).join('')}<div class="row"><button class="btn main" data-do="close">Close</button></div>`);
});
