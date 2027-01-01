/** The next rate on the way to where it should be: quick to pick up, slower to roll out, and then a full stop. */
export function ease(now: number, want: number): number {
  const next = now + (want - now) * (want > now ? 0.45 : 0.25);
  return Math.abs(want - next) < 0.03 ? want : next;
}
