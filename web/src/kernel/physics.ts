import type { RideDoc } from './types.ts';

const memo = new Map<string, number>();
/** Flat-road speed in m/s for a power. The same model as Ride.speed in Java: keep the two identical. mass includes the bike. */
export function speed(w: number, mass: number): number {
  if (w <= 0) return 0;
  const key = w + '|' + mass, hit = memo.get(key);
  if (hit !== undefined) return hit;
  let lo = 0, hi = 30;
  for (let i = 0; i < 30; i++) { const v = (lo + hi) / 2; if (0.005 * mass * 9.81 * v + 0.5 * 1.2 * 0.32 * v * v * v > w) hi = v; else lo = v; }
  if (memo.size > 5000) memo.clear();
  memo.set(key, lo);
  return lo;
}

/** Metres covered after each of the first secs seconds, to 0.1 m. */
export function track(ride: Pick<RideDoc, 'w' | 'kg'>, secs: number): number[] {
  const mass = (ride.kg || 79.4) + 9, out: number[] = [];
  let m = 0;
  for (let i = 0; i < Math.min(secs, ride.w.length); i++) { m += speed(ride.w[i]!, mass); out.push(Math.round(m * 10) / 10); }
  return out;
}
