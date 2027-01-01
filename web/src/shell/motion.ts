import { ease } from './ease.ts';

/** Movement that follows your legs. Only transforms are animated, so the tablet moves finished pictures and never redraws them. */
export const still = matchMedia('(prefers-reduced-motion:reduce)').matches;

/** One endless movement, standing still until it gets a rate. */
export function loop(e: Element, frames: Keyframe[], ms: number, at = 0, easing = 'linear'): Animation {
  const a = e.animate(frames, { iterations: Infinity, duration: ms, easing }); a.pause(); a.currentTime = at * ms; return a;
}
export const spin = (e: Element, ms: number, from = 0, turns = 1) => loop(e, [{ transform: `rotate(${from}deg)` }, { transform: `rotate(${from + 360 * turns}deg)` }], ms);

/** Runs animations together at one rate. Call it several times a second; it speeds up and slows down by itself. */
export function drive(runs: Animation[], close = false): { to(rate: number): void; stop(): void } {
  let now = 0;
  const set = (r: number) => {
    if (r === now || still) return;
    if (!r) runs.forEach(a => a.pause()); else for (const a of runs) { a.updatePlaybackRate(r); if (!now) a.play(); }
    now = r;
  };
  return { to: want => set(ease(now, want, close)), stop: () => set(0) };
}
