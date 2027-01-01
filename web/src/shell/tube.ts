import type { Item } from './lists.ts';

/** What NewPipe's library says about an entry. Videos in the history and in playlists come without an address, but their picture names them. */
export interface Clip { kind: 'STREAM' | 'CHANNEL' | 'PLAYLIST'; url: string; title: string; by: string; art: string }

export function clip(i: Item): Clip | null {
  const m = /\/item\/(stream|channel|playlist)\/0\?url=([^&]+)/.exec(i.id), pic = /\/vi(?:_webp)?\/([\w-]{11})\//.exec(i.art);
  let url = ''; try { url = m ? decodeURIComponent(m[2]!) : pic && !i.id.includes('/item/') ? 'https://www.youtube.com/watch?v=' + pic[1] : ''; } catch { /* not an address */ }
  return url.startsWith('https://') ? { kind: (m?.[1] ?? 'stream').toUpperCase() as Clip['kind'], url, title: i.title, by: i.sub, art: i.art } : null;
}
/** Every video once, in order. */
export function clips(list: Item[] | null | undefined, kind?: Clip['kind']): Clip[] {
  const seen = new Set<string>();
  return (list ?? []).map(clip).filter((c): c is Clip => !!c && (!kind || c.kind === kind) && !seen.has(c.url) && !!seen.add(c.url));
}
/** The channels watched most lately, most watched first. A channel counts from its second video. */
export function favourites(seen: Clip[], max = 3): string[] {
  const n = new Map<string, number>(); for (const c of seen.slice(0, 60)) if (c.by) n.set(c.by, (n.get(c.by) ?? 0) + 1);
  return [...n].filter(x => x[1] > 1).sort((a, b) => b[1] - a[1]).slice(0, max).map(x => x[0]);
}
