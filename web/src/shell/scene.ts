import { el } from '../kernel/legacy.ts';
import { drive, loop, spin } from './motion.ts';

/** The desert behind every screen. The home screen's bike turns when you turn the real one; on the road the layers slide by at their own depth. */
const LAYERS = '<i class="sun"></i><i class="lay clouds"></i><i class="lay range"></i><i class="lay mesas"></i>';
const svg = (box: string, body: string) => `<svg viewBox="${box}" stroke-linejoin="round" stroke-linecap="round">${body}</svg>`;

// The bike is drawn 1 / 0.355 times larger. bike.svg is everything except what turns here.
const K = 0.355, ARM = 143, ARM_AT = 144;   // the crank's length, and its angle when nobody pedals
const WHEEL = svg('-180 -180 360 360', `<g stroke="#121516" stroke-width="7"><circle r="173" fill="#1E2122"/><circle r="126" fill="#3A3F41"/><circle r="104" fill="#1E2122" stroke="none"/></g>
  <g fill="none" stroke="#565B5D" stroke-width="9"><path d="M104 -106A149 149 0 0 1 141 48M-104 106A149 149 0 0 1 -141 -48"/></g><g fill="#565B5D"><circle cx="84" r="9"/><circle cx="-42" cy="73" r="9"/><circle cx="-42" cy="-73" r="9"/></g>`);
const RING = svg('-100 -100 200 200', `<circle r="86" fill="none" stroke="#E3202B" stroke-width="24"/>${[0, 72, 144, 216, 288].map(a => `<path d="M0 -42V-82" stroke="#E3202B" stroke-width="26" transform="rotate(${a})"/>`).join('')}<circle r="54" fill="#1E2122"/>`);
const arm = (near: boolean) => svg('-20 -20 190 40', `<path d="M0 0H${ARM}" stroke="#121516" stroke-width="32"/><path d="M0 0H${ARM}" stroke="${near ? '#4A4F51' : '#2A2E30'}" stroke-width="18"/>${near ? '<circle r="15" fill="#8C9193"/>' : ''}`);
const PEDAL = svg('-46 -18 92 36', '<rect x="-40" y="-12" width="80" height="24" rx="5" fill="#1E2122" stroke="#121516" stroke-width="7"/>');

let legs: ReturnType<typeof drive>;
export function build(): void {
  el('#sRoad').innerHTML = LAYERS;
  const crank = (near: boolean) => `<div class="crank" style="transform:rotate(${near ? ARM_AT : ARM_AT + 180}deg)">${arm(near)}<div class="foot" style="left:${ARM * K}px;transform:rotate(${near ? -ARM_AT : 180 - ARM_AT}deg)">${PEDAL}</div></div>`;
  el('#sHome').innerHTML = LAYERS + `<i class="lay ground"></i><div id="bike"><div class="fly">${WHEEL}</div>${crank(false)}<img src="bike.svg" alt=""><div class="ring">${RING}</div>${crank(true)}</div>`;
  const all = (s: string) => [...document.querySelectorAll('#bike ' + s)], runs = [spin(all('.fly')[0]!, 400), spin(all('.ring')[0]!, 1000)];
  for (const [i, from] of [[0, ARM_AT + 180], [1, ARM_AT]] as const) runs.push(spin(all('.crank')[i]!, 1000, from), spin(all('.foot')[i]!, 1000, -from, -1));
  legs = drive(runs, true);
}
/** rpm of the real bike, several times a second. Nothing runs while it stands still or another screen is open. */
export function turn(rpm: number, seen: boolean): void { if (seen) legs.to(Math.round(rpm / 2) / 30); else legs.stop(); }

/** The far layers of the road: each goes slower than the one in front of it. */
export const distance = () => ([['range', 170e3], ['mesas', 62e3]] as const).map(([name, ms]) => loop(el('#sRoad .' + name), [{ transform: 'translateX(0)' }, { transform: 'translateX(-1280px)' }], ms));
