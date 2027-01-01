import type { RideSong, RideSummary } from '../kernel/types.ts';

export interface PowerSong { id: string; title: string; artist: string; best: number; ride: number }

/** The song of the strongest minute of a ride. */
export function powerSong(r: Pick<RideSummary, 'songs'>): RideSong | undefined {
  return (r.songs ?? []).reduce<RideSong | undefined>((a, s) => s.best > (a?.best ?? 0) ? s : a, undefined);
}

/** Strongest first. Each ride brings its power song, and every other song with a minute well above that ride's average. */
export function powerSongs(rides: RideSummary[], most = 30): PowerSong[] {
  const out = new Map<string, PowerSong>();
  for (const r of rides) {
    const top = powerSong(r); if (!top) continue;
    for (const s of r.songs!) if (s === top || s.best >= r.avgW * 1.1 && s.best > 0) {
      const old = out.get(s.id); if (!old || s.best > old.best) out.set(s.id, { id: s.id, title: s.title, artist: s.artist, best: s.best, ride: r.id });
    }
  }
  return [...out.values()].sort((a, b) => b.best - a.best || b.ride - a.ride).slice(0, most);
}

/** The list from one song on, then from the top, so a tap on any song still plays them all. */
export const from = (ids: string[], id: string): string[] => { const i = Math.max(0, ids.indexOf(id)); return [...ids.slice(i), ...ids.slice(0, i)]; };
export function shuffle(ids: string[], random = Math.random): string[] {
  const a = [...ids]; for (let i = a.length - 1; i > 0; i--) { const k = Math.floor(random() * (i + 1)); [a[i], a[k]] = [a[k]!, a[i]!]; } return a;
}
