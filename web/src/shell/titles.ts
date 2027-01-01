import type { Item } from './lists.ts';

/** Films and shows from Cinemeta, the public catalogue Stremio-style apps such as Nuvio use. Its ids are IMDb's, which Nuvio opens. */
const KINDS: Record<string, string> = { movie: 'Movie', series: 'Series' };
interface Meta { id?: unknown; type?: unknown; name?: unknown; poster?: unknown; releaseInfo?: unknown }

/** One catalogue answer. An item's id is "type:id". Anything that is not a film or a show is left out. */
export function titles(answer: unknown): Item[] {
  const metas = (answer as { metas?: Meta[] } | null)?.metas;
  if (!Array.isArray(metas)) return [];
  return metas.flatMap(m => {
    const type = String(m?.type), id = String(m?.id), kind = KINDS[type];
    if (!kind || !/^tt\d+$/.test(id) || typeof m.name !== 'string') return [];
    const year = String(m.releaseInfo ?? '').replace(/[-–]$/, '');
    return [{ id: `${type}:${id}`, title: m.name, sub: year ? `${kind}  ·  ${year}` : kind, art: typeof m.poster === 'string' && m.poster.startsWith('https://') ? m.poster : '', song: true }];
  });
}
/** Shows and films in turn, so that the best of each comes first. */
export const mixed = (a: Item[], b: Item[]): Item[] => Array.from({ length: Math.max(a.length, b.length) }, (_, i) => [a[i], b[i]]).flat().filter((x): x is Item => !!x);
