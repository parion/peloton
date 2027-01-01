import { bike, el, esc, json, legacy } from '../kernel/legacy.ts';
import { icon } from './icons.ts';
import { Lists, type Item } from './lists.ts';
import { blank, cover, nowCard, openPlaying, player, sorry } from './music.ts';
import { clips, favourites, type Clip } from './tube.ts';
import * as nuvio from './nuvio.ts';
import { NUVIO } from './nuvio.ts';

/** The video screen. A menu picks the app: NewPipe's videos, or titles to open in Nuvio (nuvio.ts). NewPipe finds and plays its videos; Video.java is the link. The card on the left is the music screen's. */
type Tab = 'you' | 'library' | 'search';
const TABS: [Tab, string][] = [['you', 'For you'], ['library', 'Library'], ['search', 'Search']];
const HISTORY = 'history', LISTS = 'playlists';
/** Shelves for everyone: the heading and the words NewPipe looks for. */
const TOPICS: [string, string][] = [['Ride somewhere else', 'virtual cycling scenic ride 4k'], ['Follow a workout', 'indoor cycling workout'], ['On the trail', 'mountain bike pov trail'], ['Race day', 'road cycling race highlights']];
const STARTERS = ['Virtual ride Alps', 'Indoor cycling 30 minutes', 'Downhill MTB POV', 'Tour de France highlights', 'Travel documentary', 'Stand-up comedy'];

/** The apps in the menu. NewPipe is how we watch YouTube. */
const APPS: [string, string][] = [['org.schabi.newpipe', 'YouTube'], [NUVIO, 'Nuvio']];
let picking = false, nTab: nuvio.Tab = 'you', nWords = '';
const app = () => bike.pref('video_app') === NUVIO && legacy.hasApp(NUVIO) ? NUVIO : APPS[0]![0];
function menu(): void {
  const at = app(), m = box('.pick'), l = APPS.filter(([p]) => p !== NUVIO || legacy.hasApp(p));
  const html = `<button class="press sel" data-vid="pick" aria-haspopup="menu" aria-expanded="${picking}">${esc(l.find(a => a[0] === at)![1])}${icon('down')}</button>`
    + (picking ? `<div role="menu">${l.map(([p, name]) => `<button class="press" role="menuitemradio" aria-checked="${p === at}" data-vapp="${p}">${esc(name)}</button>`).join('')}</div>` : '');
  if (m.dataset.h !== html) { m.dataset.h = html; m.innerHTML = html; }
}

let tab: Tab = 'you', path: { id: string; title: string }[] = [], words = '', left = false, title: string | undefined;
let shown: Clip[][] = [];   // the lists on screen, so that a tap knows what comes after
const isOpen = () => legacy.screen() === 'video', box = (s: string) => el('#video ' + s);
const lists = new Lists(id => { if (id.startsWith('find:')) bike.videoFind(id.slice(5)); else bike.videoBrowse(id); }, () => { if (isOpen()) library(); });
export const items = (id: string | null, list: Item[] | null) => lists.items(id, list);

const put = (l: Clip[]) => shown.push(l) - 1;
const tap = (n: number, i: number) => `data-clip="${n}:${i}"`;
const card = (c: Clip, n: number, i: number) => `<button class="cd press" ${tap(n, i)}>${cover(c, '', 'play')}<b>${esc(c.title)}</b><span>${esc(c.by)}</span></button>`;
function row(c: Clip, n: number, i: number): string {
  const on = player().song, now = on?.video && on.title === c.title, page = c.kind !== 'STREAM';
  return `<button class="sg press${now ? on.playing ? ' on' : ' on held' : ''}" ${tap(n, i)}>${cover(c, '', c.kind === 'CHANNEL' ? 'face' : 'play')}<div><b>${esc(c.title)}</b><span>${esc(page ? c.kind === 'CHANNEL' ? 'Channel' : `Playlist  \u00b7  ${c.by}` : c.by)}</span></div>${page ? icon('out') : '<em><u></u><u></u><u></u></em>'}</button>`;
}
const shelf = (name: string, l: Clip[]) => { if (!l.length) return ''; const s = l.slice(0, 15), n = put(s); return `<h3>${esc(name)}</h3><div class="shelf">${s.map((c, i) => card(c, n, i)).join('')}</div>`; };
const rows = (l: Clip[]) => { const n = put(l); return l.map((c, i) => row(c, n, i)).join(''); };
const mine = () => { const l = lists.want(LISTS); return l?.length ? `<h3>Your playlists</h3><div class="covs">${l.map(i => `<button class="cd press" data-vlist="${esc(i.id)}">${cover(i, '', 'play')}<b>${esc(i.title)}</b></button>`).join('')}</div>` : ''; };

function forYou(): string {
  const seen = clips(lists.want(HISTORY), 'STREAM'), old = new Set(seen.map(c => c.url));
  const more = favourites(seen).map(by => shelf(`More from ${by}`, clips(lists.want('find:' + by), 'STREAM').filter(c => c.by === by && !old.has(c.url)))).join('');
  const topics = TOPICS.map(([name, w]) => { const l = lists.want('find:' + w); return l === undefined ? `<h3>${name}</h3><div class="shelf">${blank(4, 'cd')}</div>` : l === null ? '' : shelf(name, clips(l, 'STREAM')); }).join('');
  const all = shelf('Watch again', seen) + more + mine() + topics;
  return all || sorry('topics');
}
function yours(): string {
  const other = legacy.otherMedia();
  return `<div class="folds"><button class="press" data-vlist="${HISTORY}">History</button><button class="press out" data-app="org.schabi.newpipe" aria-label="Open NewPipe, another app">Open NewPipe${icon('out')}</button></div>`
    + (mine() || '<h3>Your playlists</h3><p class="note">Playlists you make or bookmark in NewPipe show up here.</p>') + (other ? `<h3 class="others">Other apps</h3><div class="grid">${other}</div>` : '');
}
function folder(f: { id: string; title: string }): string {
  const l = lists.want(f.id), c = clips(l, 'STREAM');
  return `<div class="fold"><div><h2>${esc(f.title)}</h2>${c.length ? `<p>${c.length} video${c.length > 1 ? 's' : ''}</p>` : ''}</div></div>` + (l === undefined ? blank(5, 'sg') : l === null ? sorry(f.id) : c.length ? rows(c) : '<p class="note">Nothing in here yet.</p>');
}
function results(): string {
  if (!words) return `<h3>Try one of these</h3><div class="folds">${[...new Set([...(json<string[]>(bike.pref('video_finds')) ?? []), ...STARTERS])].slice(0, 6).map(w => `<button class="press" data-find="${esc(w)}">${esc(w)}</button>`).join('')}</div>`;
  const r = lists.want('find:' + words), c = clips(r); return r === undefined ? blank(5, 'sg') : r === null ? sorry('find:' + words) : c.length ? rows(c) : `<p class="note">Nothing found for \u201c${esc(words)}\u201d.</p>`;
}
function library(): void {
  const b = box('.mbody'), at = path[path.length - 1], p = player();
  menu();
  const other = app() === NUVIO;
  el<HTMLInputElement>('#vWords').placeholder = other ? 'Movie or show' : 'Video, channel or topic';
  if (other) {
    box('.mtabs').innerHTML = TABS.filter(([k]) => k !== 'library').map(([k, t]) => `<button role="tab" aria-selected="${k === nTab}" data-vtab="${k}">${t}</button>`).join('');
    box('.mfind').classList.toggle('on', nTab === 'search');
    draw(b, nuvio.page(nTab, nWords));
    return;
  }
  const stuck = !p.tube ? '<h2>NewPipe is not installed</h2><p class="note">It is the app that plays YouTube videos here.</p>'
    : !p.allowed ? '<h2>Let Switchback see the player</h2><p class="note">Android asks for notification access before one app may control another. Switchback only uses it for music and videos and reads no notifications.</p><button class="btn main mbtn" data-mus="access">Open the setting</button>' : '';
  box('.mtabs').innerHTML = at ? `<button class="press mback" data-vid="up" aria-label="Back">${icon('back')}</button>` : TABS.map(([k, t]) => `<button role="tab" aria-selected="${k === tab}" data-vtab="${k}">${t}</button>`).join('');
  box('.mfind').classList.toggle('on', !stuck && !at && tab === 'search');
  shown = []; draw(b, stuck || (at ? folder(at) : tab === 'you' ? forYou() : tab === 'library' ? yours() : results()));
}
/** Only when it changed, and keeping your place. */
function draw(b: HTMLElement, html: string): void {
  if (b.dataset.h === html) return;
  const y = b.scrollTop, x = [...b.querySelectorAll('.shelf')].map(s => [s.previousElementSibling?.textContent, s.scrollLeft] as const); b.dataset.h = html; b.innerHTML = html; b.scrollTop = y;
  b.querySelectorAll('.shelf').forEach(s => { s.scrollLeft = x.find(k => k[0] === s.previousElementSibling?.textContent)?.[1] ?? 0; });
}
const go = (f: () => void) => { f(); box('.mbody').scrollTop = 0; library(); };
nuvio.onChange(() => { if (isOpen()) library(); });

const topic = (id: string) => id.startsWith('find:');
const refresh = (age: number) => { lists.stale(age, id => !topic(id)); lists.stale(6 * 3600e3, topic); };
export function open(): void { picking = false; bike.musicDo('look', ''); refresh(60e3); nuvio.refresh(); legacy.show('video'); title = player().song?.title; nowCard(); library(); }
/** The Android back button. True when there was a folder to leave. */
export function back(): boolean { if (picking) { picking = false; menu(); return true; } if (!path.length) return false; go(() => path.pop()); return true; }
/** Something else plays, or it paused. */
export function changed(): void { if (!isOpen()) return; if (title !== player().song?.title) { title = player().song?.title; lists.forget(HISTORY); } library(); }
// Back from NewPipe: there is something new in the history, and maybe a new playlist
document.addEventListener('visibilitychange', () => { if (document.hidden) { left = true; return; } if (!left) return; left = false; refresh(0); if (isOpen()) { nowCard(); library(); } });

function find(w: string): void {
  w = w.trim(); if (!w) return; const f = el<HTMLInputElement>('#vWords'); f.value = w; f.blur();
  if (app() !== NUVIO) bike.setPref('video_finds', JSON.stringify([w, ...(json<string[]>(bike.pref('video_finds')) ?? []).filter(x => x !== w)].slice(0, 6)));
  go(() => { if (app() === NUVIO) nWords = w; else words = w; });
}
document.addEventListener('click', e => {
  // A tap anywhere else closes the menu
  if (picking && !(e.target as Element).closest('#video .pick')) { picking = false; menu(); }
  const t = (e.target as Element).closest<HTMLElement>('[data-vid],[data-vapp],[data-vtab],[data-vlist],[data-clip],[data-title],#video [data-find],#video [data-again]'); if (!t) return; const d = t.dataset;
  if (d.vapp) go(() => { bike.setPref('video_app', d.vapp!); picking = false; path = []; });
  else if (d.vid === 'pick') { picking = !picking; menu(); }
  else if (d.vtab) go(() => { if (app() === NUVIO) nTab = d.vtab as nuvio.Tab; else tab = d.vtab as Tab; });
  else if (d.title) nuvio.play(d.title);
  else if (d.find) find(d.find);
  else if (d.again) go(() => { if (app() === NUVIO) nuvio.drop(d.again!); else if (d.again === 'topics') for (const [, w] of TOPICS) lists.drop('find:' + w); else lists.drop(d.again!); });
  else if (d.vlist) go(() => path.push({ id: d.vlist!, title: d.vlist === HISTORY ? 'History' : lists.find(d.vlist!)?.title ?? '' }));
  else if (d.clip) {
    const [n, i] = d.clip.split(':').map(Number) as [number, number], l = shown[n], c = l?.[i]; if (!c) return;
    if (c.kind !== 'STREAM') bike.videoPage(c.kind, c.url, c.title);
    // Only a playlist goes on to the next video by itself
    else { const many = path.length && path[path.length - 1]!.id !== HISTORY; bike.videoPlay(JSON.stringify((many ? l! : [c]).map(x => ({ url: x.url, title: x.title }))), many ? i : 0); }
  } else if (d.vid === 'up') back(); else openPlaying();
});
document.addEventListener('keydown', e => { if (e.key === 'Enter' && (e.target as Element).id === 'vWords') find((e.target as HTMLInputElement).value); });
