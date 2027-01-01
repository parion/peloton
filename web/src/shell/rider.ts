import { BONE, CRANK, HIP, HUB, leg } from './legs.ts';
import { drive, loop, spin } from './motion.ts';

/** The little cyclist on the road. 120 x 120, tyres on y = 112. You have joints: every part that moves is its own small picture.
    Past rides are one filmstrip each, because the tablet cannot keep up with eight riders in ten parts. */
export interface Look { frame: string; tyre: string; jersey: string; sleeve: string; skin: string; shade: string; shorts: string; far: string; helmet: string; dark: string; shoe: string }
export const YOU: Look = { frame: '#F3EEE1', tyre: '#171A19', jersey: '#FFB000', sleeve: '#E89600', skin: '#D99B6C', shade: '#B97B50', shorts: '#171A19', far: '#2C3130', helmet: '#FFFFFF', dark: '#171A19', shoe: '#F3EEE1' };
/** Past rides: one pale colour with a little depth, so they read as shapes and not as people to look at. */
export const GHOST: Look = { frame: '#F6F1E4', tyre: '#DDD6C6', jersey: '#F6F1E4', sleeve: '#DDD6C6', skin: '#EAE3D3', shade: '#CFC8B8', shorts: '#E6DFCF', far: '#C9C2B2', helmet: '#FFFBF0', dark: '#CFC8B8', shoe: '#F6F1E4' };

const STEPS = 24, FILM = 16, REAR = 33.4, FRONT = 88;
const svg = (body: string, cls = '', style = '') => `<svg class="${cls}" style="${style}" viewBox="0 0 120 120" fill="none" stroke-linecap="round" stroke-linejoin="round">${body}</svg>`;
/** A bone lies on the x-axis of its own little box and turns around its left end. */
const bone = (cls: string, body: string) => `<svg class="bone ${cls}" viewBox="-8 -10 44 22">${body}</svg>`;
const at = (x: number, y: number, a: number) => `translate(${x.toFixed(2)}px,${y.toFixed(2)}px) rotate(${a.toFixed(4)}rad)`;
const pose = (turn: number) => { const l = leg(turn); return { thigh: at(HIP[0], HIP[1], l.thigh), shin: at(l.knee[0], l.knee[1], l.shin) }; };

/** The pictures of a shin and a thigh. */
function limb(l: Look, near: boolean): [string, string] {
  const cloth = near ? l.shorts : l.far, skin = near ? l.skin : l.shade;
  return [`<path d="M0 -3.700C7 -3.600 14 -2.800 ${BONE} -2.300V2.300C17 3.400 11 5.600 5 4.700 2 4.300 0 3.700 0 3.700A3.700 3.700 0 0 1 0 -3.700z" fill="${skin}"/><path d="M17 -2.700L${BONE} -2.400V2.400L17 3.300z" fill="${near ? l.shoe : l.shade}"/><path d="M${BONE - 2} 3.400C${BONE + 1} 4.400 ${BONE + 4.5} 3.600 ${BONE + 4.500} 1L${BONE + 4.200} -9C${BONE + 2} -9.800 ${BONE + 0.500} -7 ${BONE - 1} -2.400z" fill="${near ? l.shoe : l.far}"/>`,
    `<path d="M0 -6C9 -6.400 17 -5 ${BONE} -3.700A3.700 3.700 0 0 1 ${BONE} 3.700C16 5.600 8 6.600 0 6A6 6 0 0 1 0 -6z" fill="${skin}"/><path d="M0 -6C7 -6.300 12 -5.800 17.500 -4.900L16.500 5.500C10 6.400 5 6.400 0 6A6 6 0 0 1 0 -6z" fill="${cloth}"/>`];
}

/** Everything that is not a leg, back to front. */
function parts(l: Look, me: boolean) {
  const wheel = (x: number) => `<circle cx="${x}" cy="${HUB[1]}" r="16.600" stroke="${l.tyre}" stroke-width="3.400"/><circle cx="${x}" cy="${HUB[1]}" r="14.400" stroke="${me ? '#8B918E' : l.frame}" stroke-width="1.200"/>`;
  return {
    shadow: '<ellipse cx="60" cy="112.500" rx="47" ry="3.600" fill="#171A19" opacity=".28"/>', wheels: wheel(REAR) + wheel(FRONT),
    frame: `<g stroke="${l.frame}"><path d="M${REAR} ${HUB[1]}L48.500 69 ${HUB[0]} ${HUB[1]}z" stroke-width="2.400"/><path d="M47 64.500L${HUB[0]} ${HUB[1]}M49 70L78.500 67M${HUB[0]} ${HUB[1]}L79 71.500" stroke-width="3.400"/><path d="M77.500 62.500L80 73C81.500 80 85 85 ${FRONT} ${HUB[1]}" stroke-width="3"/></g><path d="M41 62.800C45 61.600 50 62.400 54.500 63.600" stroke="${l.dark}" stroke-width="3.400"/><path d="M77 62.500L86 60.500C91 60.500 91.500 67.500 86 68" stroke="${l.dark}" stroke-width="2.800"/>`,
    cranks: `<circle cx="${HUB[0]}" cy="${HUB[1]}" r="5" stroke="${l.dark}" stroke-width="1.800"/><path d="M${HUB[0] - CRANK} ${HUB[1]}H${HUB[0] + CRANK}" stroke="${me ? '#8B918E' : l.dark}" stroke-width="2.200"/>`,
    trunk: `<path d="M40 54C38.500 62 46 66.500 53.500 62L56 51 44 46z" fill="${l.shorts}"/><path d="M69 31L77 24" stroke="${l.skin}" stroke-width="6.500"/>
      <path d="M40.500 55C42 43 53 30 65 26.500 73 24.500 78 30 75 37 70 46 62 51 56.500 58 51 60 44.500 58.500 40.500 55z" fill="${l.jersey}"/><path d="M40.500 55C41 51.500 42.500 48 44.500 44.800L58.500 54.800 56.500 58C51 60 44.500 58.500 40.500 55z" fill="${l.sleeve}"/>
      <path d="M75 48L86.500 60.500" stroke="${l.skin}" stroke-width="4.600"/><path d="M69.500 34.500L75 48" stroke="${l.sleeve}" stroke-width="8"/><path d="M85 60L87.500 61.500" stroke="${l.dark}" stroke-width="5"/>
      <circle cx="80" cy="20.500" r="7.600" fill="${l.skin}"/><path d="M82 19.500H88" stroke="${l.dark}" stroke-width="3.200"/>
      <path d="M67 20.500C65.500 11 74 4.500 82 6 88.500 7 92.500 12 92 16.500L78 17.500C75 19 72 22 67 20.500z" fill="${l.helmet}"/><path d="M71.500 15.500C74 11.500 78 9.500 83 9.800M76.500 15.800C79 13.500 82.500 12.700 87 13.200" stroke="${l.sleeve}" stroke-width="1.900"/>`,
  };
}

/** You. */
export function rider(l = YOU): string {
  const p = parts(l, true), legs = (near: boolean) => limb(l, near).map((body, i) => bone(`${i ? 'thigh' : 'shin'} ${near ? 'near' : 'off'}`, body)).join('');
  const spokes = (x: number) => svg([0, 60, 120].map(a => `<path d="M0 -13.500V13.500" transform="translate(${x} ${HUB[1]}) rotate(${a})" stroke="#A9AFAC" stroke-width="1"/>`).join(''), 'spokes', `transform-origin:${x}px ${HUB[1]}px`);
  return svg(p.shadow) + legs(false) + svg(p.wheels) + spokes(REAR) + spokes(FRONT) + svg(p.frame) + svg(p.cranks, 'cranks', `transform-origin:${HUB[0]}px ${HUB[1]}px`) + legs(true) + svg(p.trunk, 'trunk');
}

/** A past ride: one turn of the pedals in FILM pictures side by side. */
let film = '';
export function ghost(l = GHOST): string {
  if (!film) {
    const p = parts(l, false), deg = (r: number) => (r * 180 / Math.PI).toFixed(1);
    const legs = (near: boolean, turn: number) => { const g = leg(turn), [shin, thigh] = limb(l, near); return `<g transform="translate(${g.knee[0].toFixed(2)} ${g.knee[1].toFixed(2)}) rotate(${deg(g.shin)})">${shin}</g><g transform="translate(${HIP[0]} ${HIP[1]}) rotate(${deg(g.thigh)})">${thigh}</g>`; };
    const frame = (i: number) => { const a = i / FILM * 2 * Math.PI; return `<g transform="translate(${i * 120} 0)">${p.shadow}${legs(false, a + Math.PI)}${p.wheels}${p.frame}<g transform="rotate(${deg(a)} ${HUB[0]} ${HUB[1]})">${p.cranks}</g>${legs(true, a)}${p.trunk}</g>`; };
    film = 'data:image/svg+xml,' + encodeURIComponent(`<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${FILM * 120} 120" width="${FILM * 120}" height="120" fill="none" stroke-linecap="round" stroke-linejoin="round">${Array.from({ length: FILM }, (_, i) => frame(i)).join('')}</svg>`);
  }
  return `<div class="film"><img src="${film}" alt=""></div>`;
}

/** Sets the legs in place and returns what makes them go round. */
export function pedal(body: HTMLElement): { to(rpm: number): void; stop(): void } {
  const reel = body.querySelector('.film img'), pace = (runs: Animation[]) => { const d = drive(runs); return { to: (rpm: number) => d.to(Math.round(rpm / 5) / 12), stop: d.stop }; };
  if (reel) return pace([loop(reel, [{ transform: 'translateX(0)' }, { transform: `translateX(${-120 * FILM}px)` }], 1000, Math.random(), `steps(${FILM})`)]);
  const one = (s: string) => body.querySelector<SVGElement>(s)!, runs: Animation[] = [spin(one('.cranks'), 1000)];
  for (const [side, half] of [['near', 0], ['off', 0.5]] as const) {
    const poses = Array.from({ length: STEPS + 1 }, (_, i) => pose((i / STEPS + half) * 2 * Math.PI));
    for (const part of ['thigh', 'shin'] as const) { const e = one(`.${part}.${side}`); e.style.transform = poses[0]![part]; runs.push(loop(e, poses.map(p => ({ transform: p[part] })), 1000)); }
  }
  body.querySelectorAll('.spokes').forEach(w => runs.push(spin(w, 420)));
  runs.push(loop(one('.trunk'), ['0', '-0.9px', '0', '-0.9px', '0'].map(y => ({ transform: `translateY(${y})` })), 1000));   // once for each leg
  return pace(runs);
}
