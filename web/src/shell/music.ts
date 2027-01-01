import type { LiveState, RideSummary } from '../kernel/types.ts';
import { bike, el, esc, json, legacy } from '../kernel/legacy.ts';
import { icon, type Icon } from './icons.ts';
import { bend, clock, wavePath } from './wave.ts';
import { Lists, type Item } from './lists.ts';
import { sortOut, type Kept } from './mixes.ts';
import { still } from './motion.ts';
import { from, powerSong, powerSongs, shuffle } from './power.ts';

/** The music screen, the small player in the bar and the wave above the bar. Metrolist does the playing; Music.java is the link. */
interface Song { title: string; artist: string; own: boolean; video?: boolean; app?: string; watch?: boolean; playing: boolean; wait: boolean; dur: number; at: number; when: number; art: string; tint: string; can: Record<string, unknown> }
export interface State { tube?: boolean; installed?: boolean; allowed?: boolean; vol?: number; song?: Song }
type Tab = 'you' | 'library' | 'search';
const TABS: [Tab, string][] = [['you', 'For you'], ['library', 'Library'], ['search', 'Search']];
/** Folder names of Metrolist's car library (AutomotiveMediaLibrary.kt there). */
const HOME = 'auto:home', MINE = 'auto:youtube-playlists', HISTORY = 'auto:history', POWER = 'power', FOLDERS: [string, string][] = [[POWER, 'Power songs'], ['auto:liked', 'Liked songs'], ['auto:playlists', 'Playlists'], ['auto:albums', 'Albums'], ['auto:artists', 'Artists'], ['auto:top', 'Your top 100'], ['auto:downloads', 'Downloads']];
const STARTERS = ['Workout hits', '90s rock', 'Running house', 'Hip hop workout', 'Classic rock', 'Country hits'];

let now: State = {}, tab: Tab = 'you', path: { id: string; title: string; sub: string; art: string }[] = [], words = '', noted: Item[] | null | undefined, left = false, redraw = () => { };
const isOpen = () => legacy.screen() === 'music';
const box = <T extends HTMLElement>(s: string) => el<T>('#music ' + s);
/** The card on the left is the same on the music and the video screen. */
const side = () => legacy.screen() === 'video' ? '#video' : isOpen() ? '#music' : '';
export const player = () => now;
export const playing = () => now.song ? now.song.watch ? 'video' : 'music' : '';
/** Back to the app that plays. NewPipe goes straight back to its picture. */
export const openPlaying = () => { const s = now.song; if (s?.video) bike.videoBack(); else if (s?.app) bike.open(s.app); };

/* ---- asking Metrolist ---- */
const lists = new Lists(id => { if (id.startsWith('find:')) bike.musicFind(id.slice(5)); else bike.musicBrowse(id); }, () => { if (isOpen()) library(); });
const want = (id: string) => id === POWER ? power() : lists.want(id);
export const items = (id: string | null, list: Item[] | null) => lists.items(id, list);

/** Songs this rider was strongest to, from their own rides. Kept here, so they work without Metrolist's library. */
const day = (t: number) => new Date(t).toLocaleDateString([], { month: 'short', day: 'numeric' });
const power = (): Item[] => powerSongs(legacy.rides()).map(s => ({ id: s.id, title: s.title, sub: `${s.best} W on ${day(s.ride)}`, art: bike.songArt(s.id), song: true }));
const playPower = (order: (ids: string[]) => string[]) => bike.musicDo('list', JSON.stringify(order(power().map(i => i.id))));
/** The power song on the summary of a ride. */
export function powerCard(r: RideSummary): string {
  const s = powerSong(r); if (!s) return '';
  return `<button class="press psong" data-powered="${esc(s.id)}" aria-label="Play your power song">${cover({ art: bike.songArt(s.id) })}<div><em>Power song</em><b>${esc(s.title)}</b><span>${esc(s.artist)}</span></div><div class="pw"><b>${s.best} W</b><span>strongest minute</span></div><i class="pl">${icon('go')}</i></button>`;
}

/* ---- drawing ---- */
export const cover = (i: { art: string }, cls = '', pic: Icon = 'note') => `<i class="cov ${cls}">${icon(pic)}${i.art ? `<img src="${esc(i.art)}" alt="" loading="lazy" onerror="this.remove()">` : ''}</i>`;
const card = (i: Item, power?: unknown) => `<button class="cd press" ${power === true ? 'data-power' : i.song ? 'data-play' : 'data-open'}="${esc(i.id)}">${cover(i)}<b>${esc(i.title)}</b><span>${esc(i.sub)}</span></button>`;
const row = (i: Item, power?: unknown) => `<button class="sg press${now.song && i.song && i.title === now.song.title ? now.song.playing ? ' on' : ' on held' : ''}" ${power === true ? 'data-power' : i.song ? 'data-play' : 'data-open'}="${esc(i.id)}">${cover(i)}<div><b>${esc(i.title)}</b><span>${esc(i.sub)}</span></div><em><u></u><u></u><u></u></em></button>`;
export const blank = (n: number, cls: string) => Array.from({ length: n }, () => `<div class="${cls} wait"><i class="cov"></i><b></b></div>`).join('');
export const sorry = (id: string) => `<p class="note">That did not load. Check the Wi-Fi, then try again.</p><button class="btn mbtn" data-again="${esc(id)}">Try again</button>`;
const shuffled = (i: Item) => i.id.endsWith('/__shuffle__');

function folder(f: { id: string; title: string; sub: string; art: string }): string {
  const all = want(f.id), list = all?.filter(i => !shuffled(i)), mix = all?.find(shuffled), first = list?.find(i => i.song);
  return `<div class="fold">${cover({ art: f.art || list?.[0]?.art || '' }, 'big')}<div><h2>${esc(f.title)}</h2><p>${esc(f.sub || (list?.length ? `${list.length} ${first ? list.length === 1 ? 'song' : 'songs' : 'in here'}` : ''))}</p>${first && f.id === POWER ? `<button class="btn main mbtn" data-power="">Play</button><button class="btn mbtn" data-power="?">Shuffle</button>` : first ? `<button class="btn main mbtn" data-play="${esc(first.id)}">Play</button>${mix ? `<button class="btn mbtn" data-play="${esc(mix.id)}">Shuffle</button>` : ''}` : ''}</div></div>`
    + (all === undefined ? blank(5, 'sg') : all === null ? sorry(f.id) : list!.length ? list!.map(i => row(i, f.id === POWER)).join('') : f.id === POWER ? '<p class="note">Ride with music on. The song of your strongest minute lands here after every ride.</p>' : '<p class="note">Nothing in here yet.</p>');
}
const shelf = (title: string, list: Item[], power?: boolean) => list.length ? `<h3>${title}</h3><div class="shelf">${list.slice(0, 20).map(i => card(i, power)).join('')}</div>` : '';
function forYou(): string {
  const home = want(HOME), own = want(MINE) ?? [], lately = want(HISTORY)?.filter(i => !shuffled(i)) ?? [];
  const { mixes, rest, keep } = sortOut(home?.filter(i => !shuffled(i)) ?? [], json<Kept[]>(bike.pref('music_mixes')) ?? [], Date.now());
  if (mixes.length && home !== noted) { noted = home; bike.setPref('music_mixes', JSON.stringify(keep)); }
  return (home === undefined ? `<h3>Your mixes</h3><div class="covs">${blank(5, 'cd')}</div>` : shelf('Your mixes', mixes)) + shelf('Your playlists', own) + shelf('Power songs', power(), true) + shelf('Played lately', lately)
    + (home === undefined ? '' : `<h3>${mixes.length ? 'More for you' : 'Picked for you'}</h3>` + (!home?.length ? sorry(HOME) : `<div class="covs">${rest.map(i => card(i)).join('')}</div>`));
}
function yours(): string {
  const lists = want('auto:playlists');
  return `<div class="folds">${FOLDERS.map(([id, t]) => `<button class="press" data-open="${id}">${esc(t)}</button>`).join('')}<button class="press out" data-app="com.metrolist.music" aria-label="Open Metrolist, another app">Open Metrolist${icon('out')}</button></div>`
    + (lists?.length ? `<h3>Your playlists</h3><div class="covs">${lists.map(i => card(i)).join('')}</div>` : '<h3>Your own playlists</h3><p class="note">Sign in inside Metrolist and your YouTube Music library shows up here.</p>');
}
function results(): string {
  if (!words) return `<h3>Try one of these</h3><div class="folds">${[...new Set([...(json<string[]>(bike.pref('music_finds')) ?? []), ...STARTERS])].slice(0, 6).map(w => `<button class="press" data-find="${esc(w)}">${esc(w)}</button>`).join('')}</div>`;
  const r = want('find:' + words); return r === undefined ? blank(5, 'sg') : r === null ? sorry('find:' + words) : r.length ? r.map(i => row(i)).join('') : `<p class="note">Nothing found for \u201c${esc(words)}\u201d.</p>`;
}

/** The right-hand side. */
function library(): void {
  const body = box('.mbody'), at = path[path.length - 1], stuck = !now.installed ? '<h2>Metrolist is not installed</h2><p class="note">It is the app that plays YouTube Music here.</p>'
    : !now.allowed ? '<h2>Let Switchback see the player</h2><p class="note">Android asks for notification access before one app may control another. Switchback only uses it for music and reads no notifications.</p><button class="btn main mbtn" data-mus="access">Open the setting</button>' : '';
  box('.mtabs').innerHTML = at ? `<button class="press mback" data-mus="back" aria-label="Back">${icon('back')}</button>` : TABS.map(([k, t]) => `<button role="tab" aria-selected="${k === tab}" data-mtab="${k}">${t}</button>`).join('');
  box('.mfind').classList.toggle('on', !stuck && !at && tab === 'search');
  const html = stuck || (at ? folder(at) : tab === 'you' ? forYou() : tab === 'library' ? yours() : results());
  if (body.dataset.h !== html) { body.dataset.h = html; const y = body.scrollTop; body.innerHTML = html; body.scrollTop = y; }
}
const go = (f: () => void) => { f(); box('.mbody').scrollTop = 0; library(); };

/** The card on the left. */
export function nowCard(): void {
  const at = side(); if (!at) return;
  const s = now.song, c = el(at + ' .now'), tv = at === '#video'; c.style.backgroundColor = s?.tint ?? ''; c.classList.toggle('none', !s);
  const html = s ? `${s.watch ? cover(s, 'wide', 'play') : cover(s, 'huge')}<b class="mt">${esc(s.title)}</b><span class="ma">${esc(s.artist)}</span>
    ${s.watch ? `<button class="press full" data-vid="back">${icon('full')}Full screen</button>` : ''}
    <div class="seek"><svg viewBox="0 0 248 36" aria-hidden="true"><path class="rest"/><path class="done"/><circle r="8"/></svg><div><span></span><span></span></div></div>
    <div class="mc"><button class="press" data-mus="prev" aria-label="Previous">${icon('prev')}</button><button class="press pl" data-mus="toggle" aria-label="${s.playing ? 'Pause' : 'Play'}">${icon(s.playing ? 'pause' : 'go')}</button><button class="press" data-mus="next" aria-label="Next">${icon('next')}</button></div>
    <div class="mc sm">${s.can.TOGGLE_LIKE ? `<button class="press${liked(s) ? ' on' : ''}" data-mus="like" aria-label="Like">${icon('heart')}</button>` : '<i></i>'}<button class="press" data-mus="quieter" aria-label="Quieter">${icon('minus')}</button><i class="vol"><u style="width:${Math.round((now.vol ?? 0) * 100)}%"></u></i><button class="press" data-mus="louder" aria-label="Louder">${icon('plus')}</button></div>`
    : `<i class="cov ${tv ? 'wide' : 'huge'}">${icon(tv ? 'play' : 'note')}</i><b class="mt">${tv ? 'Nothing on' : 'Nothing playing'}</b><span class="ma">${tv ? 'Your numbers float on top' : 'Pick something to ride to'}</span>${!tv && now.installed && now.allowed ? '<button class="btn mbtn" data-mus="play">Pick up where I left off</button>' : ''}`;
  if (c.dataset.h !== html) { c.dataset.h = html; c.innerHTML = html; }
  const t = s?.title ?? ''; if (c.dataset.t !== undefined && c.dataset.t !== t && !still) c.querySelectorAll('.cov,.mt,.ma').forEach((e, i) => e.animate([{ transform: i ? 'translateY(10px)' : 'scale(.9)', opacity: 0 }, { transform: 'none', opacity: 1 }], { duration: 360, delay: i * 50, fill: 'backwards', easing: 'cubic-bezier(.2,.8,.2,1)' })); c.dataset.t = t;
  progress();
}
const liked = (s: Song) => /^remove/i.test(String(s.can.TOGGLE_LIKE));
const position = (s: Song) => Math.min(s.dur || Infinity, s.at + (s.playing && !s.wait ? Date.now() - s.when : 0));
let drag = -1;
function progress(): void {
  const s = now.song, at_ = side(), line = at_ ? document.querySelector(at_ + ' .seek') : null; if (!s || !line) return;
  const at = drag >= 0 ? drag * s.dur : position(s), b = bend(s.dur ? at / s.dur : 0, 248), [l, r] = line.querySelectorAll('span');
  line.querySelector('.done')!.setAttribute('d', b.done); line.querySelector('.rest')!.setAttribute('d', b.rest); const dot = line.querySelector('circle')!; dot.setAttribute('cx', String(b.x)); dot.setAttribute('cy', String(b.y));
  l!.textContent = clock(at / 1000); r!.textContent = s.dur ? '-' + clock((s.dur - at) / 1000) : '';
}

function mini(): void {
  const s = now.song, m = el('#mini'), on = !!s && !side(); m.classList.toggle('on', on); el('#nav').classList.toggle('short', on); if (!on) return;
  const html = `<button class="press mo" data-os="${playing()}" aria-label="${s!.watch ? 'Videos' : 'Music'}">${cover(s!, '', s!.watch ? 'play' : 'note')}<div><b>${esc(s!.title)}</b><span>${esc(s!.artist)}</span></div></button><button class="press" data-mus="toggle" aria-label="${s!.playing ? 'Pause the music' : 'Play the music'}">${icon(s!.playing ? 'pause' : 'go')}</button>${s!.watch ? `<button class="press" data-mus="out" aria-label="Open the app that is playing">${icon('out')}</button>` : `<button class="press" data-mus="next" aria-label="Next song">${icon('next')}</button>`}`;
  if (m.dataset.h !== html) { m.dataset.h = html; m.innerHTML = html; }
}

/* ---- the wave: runs while music plays, and during a ride it follows your legs ---- */
let wave: Animation | null = null, pace = 0;
function buildWave(): void {
  el('#wave').innerHTML = `<svg viewBox="0 0 2560 34" width="2560" height="34" aria-hidden="true"><path d="${wavePath(2560)} V34 H0 Z" fill="#000"/><path d="${wavePath(2560)}" fill="none" stroke="#ffb000" stroke-width="5"/></svg>`;
  if (!matchMedia('(prefers-reduced-motion:reduce)').matches) { wave = el('#wave svg').animate([{ transform: 'translateX(0)' }, { transform: 'translateX(-1280px)' }], { duration: 20000, iterations: Infinity }); wave.pause(); }
}
function flow(s: LiveState): void {
  const on = !!now.song?.playing, p = !on ? 0 : s.ride && !s.ride.paused && s.live ? Math.max(0.4, Math.min(2.4, Math.round(s.c / 10) / 5)) : 0.7;
  if (p === pace || !wave) return;
  if (!p) wave.pause(); else { wave.updatePlaybackRate(p); if (!pace) wave.play(); } pace = p;
}

/* ---- called from outside ---- */
export function state(s: State): void {
  const had = playing(), title = now.song?.title, ready = now.installed && now.allowed, end = now.song?.playing;
  now = s;
  el('#wave').classList.toggle('on', !!s.song?.playing);
  if (had !== playing()) redraw(); mini(); flow(legacy.state());
  nowCard(); if (!isOpen()) return;
  if (title !== s.song?.title) { lists.forget(HISTORY); library(); } else if (ready !== (s.installed && s.allowed) || end !== s.song?.playing) library();
}
export function start(chrome: () => void): void { redraw = chrome; buildWave(); state(json<State>(bike.music()) ?? {}); bike.musicDo('look', ''); }
// Back from Metrolist: you may have signed in, liked something or changed a playlist there
document.addEventListener('visibilitychange', () => { if (document.hidden) { left = true; return; } if (!left) return; left = false; lists.stale(isOpen() ? 15e3 : 0); if (isOpen()) library(); });
export function open(): void { bike.musicDo('look', ''); lists.stale(600e3); legacy.show('music'); nowCard(); library(); }
/** The Android back button. True when there was a folder to leave. */
export function back(): boolean { if (!path.length) return false; go(() => path.pop()); return true; }
/** Several times a second. */
export function live(s: LiveState): void {
  flow(s); const at = side(); if (!at) return; if (drag < 0) progress();
  const r = el(at + ' .toride'), t = s.ride ? `${s.ride.paused ? 'Paused' : `${s.w} W`}  \u00b7  ${s.c} rpm  \u00b7  ${clock(s.ride.t)}` : ''; r.classList.toggle('on', !!t); const x = r.querySelector('span')!; if (x.textContent !== t) x.textContent = t;
}
export const screenChanged = () => { mini(); };

function find(w: string): void {
  w = w.trim(); if (!w) return; const f = el<HTMLInputElement>('#mWords'); f.value = w; f.blur();
  bike.setPref('music_finds', JSON.stringify([w, ...(json<string[]>(bike.pref('music_finds')) ?? []).filter(x => x !== w)].slice(0, 6)));
  go(() => { words = w; });
}
document.addEventListener('click', e => {
  const t = (e.target as Element).closest<HTMLElement>('#music [data-again],#music [data-find],[data-mus],[data-mtab],[data-open],[data-play],[data-power],[data-powered]'); if (!t) return; const d = t.dataset;
  if (d.mtab) go(() => { tab = d.mtab as Tab; });
  else if (d.find) find(d.find);
  else if (d.again) go(() => { lists.drop(d.again!); });
  else if (d.power !== undefined) { playPower(d.power === '?' ? shuffle : ids => d.power ? from(ids, d.power) : ids); t.classList.add('on'); delete box('.mbody').dataset.h; }
  else if (d.powered) bike.musicDo('list', JSON.stringify([d.powered]));
  else if (d.play) { bike.musicDo('id', d.play); t.classList.add('on'); delete box('.mbody').dataset.h; }
  else if (d.open) { const i = lists.find(d.open!); go(() => path.push({ id: d.open!, title: i?.title ?? FOLDERS.find(f => f[0] === d.open)?.[1] ?? '', sub: i?.sub ?? '', art: i?.art ?? '' })); }
  else ({ toggle: () => bike.musicDo(now.song?.playing ? 'pause' : 'play', ''), play: () => bike.musicDo('play', ''), next: () => bike.musicDo('next', ''), prev: () => bike.musicDo('prev', ''), like: () => bike.musicDo('TOGGLE_LIKE', ''),
    louder: () => bike.musicDo('volume', '1'), quieter: () => bike.musicDo('volume', '-1'), access: () => bike.musicAccess(), back: () => back(), out: openPlaying } as Record<string, () => void>)[d.mus!]?.();
});
document.addEventListener('keydown', e => { if (e.key === 'Enter' && (e.target as Element).id === 'mWords') find((e.target as HTMLInputElement).value); });
// Dragging along the line moves through the song; the song jumps when the finger lifts
const where = (e: PointerEvent) => { const b = el(side() + ' .seek svg').getBoundingClientRect(); return Math.max(0, Math.min(1, (e.clientX - b.left) / b.width)); };
document.addEventListener('pointerdown', e => { if (now.song?.can.seek && now.song.dur && (e.target as Element).closest('.seek')) { drag = where(e); progress(); } });
document.addEventListener('pointermove', e => { if (drag >= 0) { drag = where(e); progress(); } });
document.addEventListener('pointerup', () => { if (drag < 0) return; const s = now.song; if (s) { const ms = Math.round(drag * s.dur); s.at = ms; s.when = Date.now(); bike.musicDo('seek', String(ms)); } drag = -1; progress(); });
document.addEventListener('pointercancel', () => { drag = -1; progress(); });
