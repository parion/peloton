/** The little cyclist on the road. 120 x 120, tyres on y = 112, and the pedalling is twelve pictures side by side. */
const FRAMES = 12, CX = 60, CY = 112 - 13 * 1.4, K = 1.4;
const px = (x: number) => +(CX + x * K).toFixed(1), py = (y: number) => +(112 + y * K).toFixed(1);

export interface Look { bike: string; body: string; skin: string; far: string }
export const YOU: Look = { bike: '#171A19', body: '#FFB000', skin: '#D99B6C', far: '#3A403D' };
export const GHOST: Look = { bike: '#F6F3EA', body: '#FFFFFF', skin: '#FFFFFF', far: '#DAD8D0' };

function leg(turn: number, colour: string, at: number): string {
  const hip = [-10, -39] as const, foot = [5.5 * Math.cos(turn), -13 + 5.5 * Math.sin(turn)] as const, L = 17;
  const dx = foot[0] - hip[0], dy = foot[1] - hip[1], d = Math.min(Math.hypot(dx, dy), 2 * L - 0.1), h = Math.sqrt(L * L - d * d / 4);
  const knee = [hip[0] + dx / 2 + h * dy / d, hip[1] + dy / 2 - h * dx / d];   // bends forward
  const X = (x: number) => +(px(x) + at).toFixed(1);
  return `<path d="M${X(hip[0])} ${py(hip[1])}L${X(knee[0]!)} ${py(knee[1]!)}L${X(foot[0])} ${py(foot[1])}l7 1" fill="none" stroke="${colour}" stroke-width="7.5"/>`;
}

export function rider(l: Look): string {
  const strip = (half: number, colour: string) => `<div class="legs"><svg viewBox="0 0 1440 120" stroke-linecap="round" stroke-linejoin="round">${Array.from({ length: FRAMES }, (_, i) => leg((i / FRAMES + half) * 2 * Math.PI, colour, i * 120)).join('')}</svg></div>`;
  const wheel = (x: number) => `<circle cx="${px(x)}" cy="${CY}" r="16.8"/>`, p = (...a: number[]) => a.map((v, i) => i % 2 ? py(v) : px(v)).join(' ');
  return `<svg viewBox="0 0 120 120"><ellipse cx="60" cy="113" rx="48" ry="4" opacity=".2"/></svg>${strip(0.5, l.far)}`
    + `<svg viewBox="0 0 120 120" fill="none" stroke-linecap="round" stroke-linejoin="round"><g stroke="${l.bike}" stroke-width="4">${wheel(-19)}${wheel(20)}<path d="M${p(-19, -13, -9, -32)}L${p(13, -32, 20, -13)}M${p(-9, -32)}L${p(0, -13, -19, -13)}M${p(0, -13)}L${p(13, -32, 12, -38, 19, -38)}"/></g></svg>${strip(0, l.bike)}`
    + `<svg viewBox="0 0 120 120" stroke-linecap="round"><path d="M${p(-10, -39)}L${p(6, -55)}" stroke="${l.body}" stroke-width="17"/><path d="M${p(6, -54)}L${p(17, -39)}" stroke="${l.body}" stroke-width="7"/><circle cx="${px(13)}" cy="${py(-64)}" r="9.8" fill="${l.skin}"/><path d="M${p(5, -66)}a12.6 11.2 0 0 1 23.8 -1.4z" fill="${l.body}"/></svg>`;
}

/** Starts the pedalling. Returns a function that sets the cadence. */
export function pedal(body: Element, still: boolean): (rpm: number) => void {
  if (still) return () => { };
  const runs = [...body.querySelectorAll('.legs svg')].map(s => s.animate([{ transform: 'translateX(0)' }, { transform: `translateX(${-120 * FRAMES}px)` }], { duration: 1000, iterations: Infinity, easing: `steps(${FRAMES})` }));
  let now = -1;
  return rpm => { const r = Math.round(rpm / 5) / 12; if (r !== now) { now = r; runs.forEach(a => a.updatePlaybackRate(r)); } };
}
