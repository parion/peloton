import type { Module } from '../kernel/types.ts';
import { el, esc, legacy } from '../kernel/legacy.ts';
import { icon, line } from './icons.ts';
import { badge } from './calendar.ts';
import { headline } from './week.ts';
import { still } from './motion.ts';

type Tab = 'ride' | 'workouts' | 'watch';
const TABS: [Tab, string][] = [['ride', 'Ride'], ['workouts', 'Workouts'], ['watch', 'Watch']];
let tab: Tab = 'ride';

const tile = (attr: string, svg: string, name: string, sub: string) => `<button class="tile press" ${attr}>${svg}<div><b>${esc(name)}</b><em>${esc(sub)}</em></div></button>`;
export const moduleIcon = (m: Module) => line(m.icon ?? '<circle cx="12" cy="12" r="8"/>');

function rideTab(modules: Module[]): string {
  const plans = legacy.workouts().filter(w => !w.test), today = Math.floor(Date.now() / 864e5) % plans.length, w = plans[today]!, mod = (m: Module) => tile(`data-mod="${m.id}"`, moduleIcon(m), m.name, m.tagline ?? '');
  const weeks = legacy.riders().map(u => {
    const n = legacy.week(u.id).n, goal = legacy.goal(u.id);
    return `<button class="wk" data-face="${u.id}"><b>${esc(u.name)}</b>${Array.from({ length: goal }, (_, i) => `<i${i < n ? ` class="on" style="--i:${i}"` : ''}></i>`).join('')}<span>${n} of ${goal}</span></button>`;
  }).join('');
  return `<button class="hero press" data-do="free">${icon('bike')}<div><b>Just ride</b><span>No plan, no class</span></div></button><div class="tiles">`
    + modules.filter(m => m.session).map(mod).join('') + tile('data-do="race"', icon('flag'), 'Race one ride', 'Pick any ride')
    + tile(`data-w="${legacy.workouts().indexOf(w)}"`, icon('mount'), w.name, `Today, ${Math.floor(w.s.reduce((a, x) => a + x[0], 0) / 60)} min`) + modules.filter(m => !m.session).map(mod).join('')
    + `</div><button class="wkhead" data-do="week">Rides in the last 7 days</button>${weeks}`;
}

export function home(modules: Module[]): void {
  const me = legacy.rider(), rides = legacy.rides(), last = rides[0], midnight = (t: number) => new Date(t).setHours(0, 0, 0, 0);
  const idle = last ? Math.round((midnight(Date.now()) - midnight(last.id)) / 864e5) : -1, [a, b] = headline(legacy.week(me.id).n, legacy.goal(me.id), idle);
  el('#headline').innerHTML = `<span>${a}</span><span>${b}</span>`;
  el('#last').textContent = last ? `Last ride ${idle === 0 ? 'today' : idle === 1 ? 'yesterday' : new Date(last.id).toLocaleDateString('en-US', idle < 7 ? { weekday: 'long' } : { month: 'short', day: 'numeric' })}: ${Math.round(last.t / 60)} min at ${Math.round(last.avgW)} watts` : '';
  el('#flame').innerHTML = badge();
  const box = el('#htab'), tabs = el('.tabs');
  tabs.innerHTML = TABS.map(([k, t]) => `<button role="tab" aria-selected="${k === tab}" data-tab="${k}">${t}</button>`).join('');
  tabs.querySelectorAll<HTMLElement>('button').forEach(t => t.onclick = () => { const from = TABS.findIndex(x => x[0] === tab); tab = t.dataset.tab as Tab; const to = TABS.findIndex(x => x[0] === tab); box.scrollTop = 0; home(modules);
    if (to !== from && !still) box.animate([{ transform: `translateX(${to > from ? 28 : -28}px)`, opacity: 0 }, { transform: 'none', opacity: 1 }], { duration: 260, easing: 'cubic-bezier(.2,.8,.2,1)' }); });
  if (tab === 'ride') box.innerHTML = rideTab(modules);
  else if (tab === 'watch') box.innerHTML = `<p class="note">Your numbers float on top of whatever you open.</p><div class="grid">${legacy.mediaTiles()}</div>`;
  else {
    box.innerHTML = legacy.workouts().map((w, i) => `<button class="wout press" data-w="${i}"><div><b>${esc(w.name)}</b><span>${esc(w.sub)}</span><br><span>${Math.floor(w.s.reduce((s, x) => s + x[0], 0) / 60)} min</span></div><canvas></canvas></button>`).join('');
    box.querySelectorAll('canvas').forEach((c, i) => legacy.profile(c, legacy.workouts()[i]!));
  }
}
