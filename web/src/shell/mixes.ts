/** Sorting out what YouTube Music suggests. Metrolist hands over its home page as one long list. */
interface Entry { id: string; title: string; sub: string; art: string; song: boolean }
export interface Kept { id: string; title: string; seen: number }
const LIST = 'auto:playlist:youtube:', MONTH = 30 * 864e5;

/** YouTube's own id inside a library id, without the VL that stands for "view list". */
export function listId(id: string): string {
  if (!id.startsWith(LIST)) return '';
  try { return atob(id.slice(LIST.length).replace(/-/g, '+').replace(/_/g, '/')).replace(/^VL/, ''); } catch { return ''; }
}
const isLiked = (i: Entry) => listId(i.id) === 'LM', isMix = (i: Entry) => listId(i.id).startsWith('RDTMAK');
/** Discover Mix, My Supermix, Replay Mix and so on. The other mixes get a new name every few days. */
const isNamed = (i: Entry) => isMix(i) && /\bsuper ?mix$|\bmix$/i.test(i.title);

/**
 * mixes: Liked Music, then the mixes made for this account. rest: everything else, in YouTube's order.
 * The home page does not show every named mix every time, so the ones seen in the last month are kept.
 */
export function sortOut<T extends Entry>(home: T[], kept: Kept[], now: number): { mixes: (T | Entry)[]; rest: T[]; keep: Kept[] } {
  const named = home.filter(isNamed), here = new Set(named.map(i => i.id));
  const old = kept.filter(k => !here.has(k.id) && now - k.seen < MONTH), signedIn = home.some(i => isLiked(i) || isMix(i));
  return {
    mixes: signedIn ? [...home.filter(isLiked), ...named, ...old.map(k => ({ id: k.id, title: k.title, sub: '', art: '', song: false })), ...home.filter(i => isMix(i) && !isNamed(i))] : [],
    rest: home.filter(i => !isLiked(i) && !isMix(i)),
    keep: [...named.map(i => ({ id: i.id, title: i.title, seen: now })), ...old],
  };
}
