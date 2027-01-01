import { bike, esc, json, legacy } from '../kernel/legacy.ts';
import { icon } from './icons.ts';
import { Lists, type Item } from './lists.ts';
import { blank, cover, sorry } from './music.ts';
import { mixed, titles } from './titles.ts';

/** Nuvio's side of the video screen. Nuvio offers no library to other apps, so the titles come from Cinemeta and a tap opens one in Nuvio.
 *  Your own library and where you stopped stay inside Nuvio. */
export const NUVIO = 'com.nuvio.app';
export type Tab = 'you' | 'search';
const API = 'https://v3-cinemeta.strem.io/catalog/';
const SHELVES: [string, string][] = [['series/top', 'Popular shows'], ['movie/top', 'Popular movies'], ['series/imdbRating', 'Top rated shows'], ['movie/imdbRating', 'Top rated movies']];

const get = async (path: string) => { const r = await fetch(API + path + '.json'); if (!r.ok) throw new Error(`${r.status}`); return titles(await r.json()); };
async function ask(id: string): Promise<Item[]> {
  if (!id.startsWith('find:')) return get(id);
  const q = '/top/search=' + encodeURIComponent(id.slice(5)), [a, b] = await Promise.all([get('series' + q), get('movie' + q)]);
  return mixed(a, b);
}
let redraw = () => { };
const lists: Lists = new Lists(id => { ask(id).then(l => lists.items(id, l), () => lists.items(id, null)); }, () => redraw());
export const onChange = (f: () => void) => { redraw = f; };
export const drop = (id: string) => { if (id === 'titles') for (const [k] of SHELVES) lists.drop(k); else lists.drop(id); };
export const refresh = () => lists.stale(6 * 3600e3);

/** Titles opened from here, newest first. */
const seen = () => json<Item[]>(bike.pref('nuvio_seen')) ?? [];
export function play(id: string): void {
  const i = seen().find(x => x.id === id) ?? lists.find(id), [type, imdb] = id.split(':') as [string, string]; if (!i) return;
  if (!bike.nuvio(type, imdb)) { legacy.sheet('<h2>Nuvio did not open</h2><p>It may have been removed.</p><div class="row"><button class="btn main" data-do="close">Close</button></div>'); return; }
  bike.setPref('nuvio_seen', JSON.stringify([i, ...seen().filter(x => x.id !== id)].slice(0, 15)));
}

const card = (i: Item) => `<button class="cd press" data-title="${esc(i.id)}">${cover(i, 'tall', 'play')}<b>${esc(i.title)}</b><span>${esc(i.sub)}</span></button>`;
const shelf = (name: string, l: Item[]) => l.length ? `<h3>${name}</h3><div class="shelf posters">${l.slice(0, 20).map(card).join('')}</div>` : '';
const open = `<div class="folds"><button class="press out" data-app="${NUVIO}" aria-label="Open Nuvio, another app">Open Nuvio${icon('out')}</button></div>`;

export function page(tab: Tab, words: string): string {
  if (tab === 'search') {
    if (!words) return '<p class="note">Look for a movie or a show. It opens in Nuvio.</p>';
    const r = lists.want('find:' + words);
    return r === undefined ? blank(5, 'sg') : r === null ? sorry('find:' + words) : r.length ? `<div class="covs posters">${r.map(card).join('')}</div>` : `<p class="note">Nothing found for \u201c${esc(words)}\u201d.</p>`;
  }
  const all = SHELVES.map(([id, name]) => { const l = lists.want(id); return l === undefined ? `<h3>${name}</h3><div class="shelf posters">${blank(5, 'cd')}</div>` : shelf(name, l ?? []); }).join('');
  return open + shelf('Opened from here', seen()) + (all || sorry('titles'));
}
