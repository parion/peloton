import type { LiveState, Module } from '../kernel/types.ts';
import { bike, el, legacy } from '../kernel/legacy.ts';
import { icon } from './icons.ts';
import { moduleIcon } from './home.ts';
import { still } from './motion.ts';

/** The parts that stay put: the rail on the left and the bar at the bottom. */
let mark = -1;   // where the amber line under the buttons is
const MAX = 3, SHORT = 1;   // modules in the bar; the rest are under All apps. SHORT: with a song in the bar

/** Draws the buttons again. Called when the screen, the rider or the ride changes. */
export function chrome(screen: string, riding: boolean, modules: Module[], open: string, song: '' | 'music' | 'video'): void {
  const mini = song && screen !== 'music' && screen !== 'video' ? song : '';   // the small player takes the place of its own button
  const on = screen === 'mod' ? open : screen === 'hist' || screen === 'sum' || screen === 'prog' || screen === 'streak' ? 'rides' : screen;
  const b = (id: string, attr: string, svg: string, name: string) => `<button class="press${id === on ? ' on' : ''}" ${attr} aria-label="${name}">${svg}${id === on ? '<u></u>' : ''}</button>`;
  // During a ride only what can be used without ending it
  const mods = (mini ? riding ? modules.filter(m => !m.session).slice(0, SHORT) : [] : modules.filter(m => !riding || !m.session).slice(0, MAX)).map(m => b(m.id, `data-mod="${m.id}"`, moduleIcon(m), m.name));
  el('#nav').innerHTML = [riding ? b('ride', 'data-do="home"', icon('bike'), 'Your ride') : b('home', 'data-do="home"', icon('home'), 'Home'), ...mods,
    riding ? '' : b('rides', 'data-do="hist"', icon('rides'), 'Your rides'), mini === 'music' ? '' : b('music', 'data-os="music"', icon('note'), 'Music'), mini === 'video' ? '' : b('video', 'data-os="video"', icon('play'), 'Videos'), b('', 'data-do="more"', icon('apps'), 'All apps')].join('');
  const u = document.querySelector<HTMLElement>('#nav .on u'), x = u ? u.getBoundingClientRect().left : -1;
  if (u && mark >= 0 && Math.abs(x - mark) > 1 && !still) u.animate([{ transform: `translateX(${mark - x}px)` }, { transform: 'none' }], { duration: 320, easing: 'cubic-bezier(.3,.9,.3,1)' });
  mark = x;
  document.body.classList.toggle('riding', riding);
  el('#sHome').classList.toggle('on', screen !== 'ride'); el('#sRoad').classList.toggle('on', screen === 'ride');
  for (const id of ['#me', '#me2']) el<HTMLImageElement>(id).src = legacy.photo();
}

const text = (e: Element, t: string) => { if (e.textContent !== t) e.textContent = t; };

/** The numbers, several times a second. */
export function live(s: LiveState): void {
  el('#link').classList.toggle('off', !s.live);
  const motor = s.live && !!s.motor && !(s.trainerOn && s.app);   // ROUVY sets the resistance while it is connected
  text(el('#dR'), s.live ? String(s.want !== undefined && s.want >= 0 ? s.want : s.r) : '\u2013');
  document.querySelectorAll<HTMLButtonElement>('[data-nudge]').forEach(b => { if (b.disabled === motor) b.disabled = !motor; });
  const h = el('#hr'), [v, l] = [h.querySelector('b')!, h.querySelector('span')!], off = s.hrOn === false;
  h.classList.toggle('ok', s.hr > 0); text(v, s.hr > 0 ? String(s.hr) : '\u2013'); text(l, s.hr > 0 ? (s.ride ? legacy.heartZone(s.hr) : 'bpm') : !s.hrDev ? 'Link heart rate' : off ? 'Off' : 'Looking');
  const beat = s.hr > 0 ? `${(60 / (Math.round(s.hr / 8) * 8 || 60)).toFixed(2)}s` : ''; if (beat && h.style.getPropertyValue('--beat') !== beat) h.style.setProperty('--beat', beat);   // in steps, or it would start over all the time
  if (s.ride) { const k = s.ride.paused ? 'go' : 'pause', p = el('#pauseBtn'); if (p.dataset.k !== k) { p.dataset.k = k; p.innerHTML = icon(k); p.setAttribute('aria-label', s.ride.paused ? 'Resume' : 'Pause'); } }
}

/** One level per tap, and about four a second while held. ResLimiter in the core has the last word. */
let hold = 0;
const stop = () => { clearTimeout(hold); hold = 0; };
document.addEventListener('pointerdown', e => {
  const b = (e.target as Element).closest<HTMLButtonElement>('[data-nudge]'); if (!b || b.disabled) return;
  stop();
  const by = +b.dataset.nudge!, again = () => { if (b.disabled) return stop(); bike.nudge(by); hold = window.setTimeout(again, 250); };
  bike.nudge(by); hold = window.setTimeout(again, 450);
});
addEventListener('contextmenu', e => e.preventDefault());   // a long press would otherwise cancel the hold
for (const e of ['pointerup', 'pointercancel', 'blur', 'visibilitychange']) addEventListener(e, stop, true);
