/** Shapes for the music player, kept apart from the screen so they can be tested. */
const TOP = 9, LOW = 25, TURN = 34;

/** The song's line: what has played runs high, what is left runs low, and the two meet in a switchback at the current moment. */
export function bend(part: number, width: number): { done: string; rest: string; x: number; y: number } {
  const pad = 9, x = Math.round((pad + Math.max(0, Math.min(1, part)) * (width - 2 * pad)) * 10) / 10, to = Math.min(width - 3, x + TURN), mid = (x + to) / 2;
  return { x, y: TOP, done: x > 3 ? `M3 ${TOP}H${x}` : '', rest: `M${x} ${TOP}C${mid} ${TOP} ${mid} ${LOW} ${to} ${LOW}H${width - 3}` };
}

/** Hills that repeat every 1280 pixels, so the strip can scroll forever without a seam. */
export function wavePath(width: number): string {
  const y = (x: number) => { const t = x / 1280 * 2 * Math.PI, high = 0.5 + 0.5 * Math.sin(t * 2 - 1) * Math.sin(t + 0.6); return 25 - 15 * high * (0.5 + 0.5 * Math.sin(t * 8 + Math.sin(t * 3))); };
  let d = ''; for (let x = 0; x <= width; x += 8) d += `${x ? 'L' : 'M'}${x} ${y(x).toFixed(1)}`;
  return d;
}

export const clock = (s: number) => { const t = Math.max(0, Math.round(s)), h = Math.floor(t / 3600), m = Math.floor(t / 60) % 60, x = String(t % 60).padStart(2, '0'); return h ? `${h}:${String(m).padStart(2, '0')}:${x}` : `${m}:${x}`; };
