import type { Api, Frame, LiveState, Module, RideDoc } from './types.ts';
import { Runner } from './runner.ts';
import { bike, el, esc, json, legacy, type Since } from './legacy.ts';
import { chrome, live } from '../shell/chrome.ts';
import { home, moduleIcon } from '../shell/home.ts';
import * as music from '../shell/music.ts';
import * as calendar from '../shell/calendar.ts';
import * as video from '../shell/video.ts';
import { drawRide, park } from '../shell/ride.ts';
import * as scene from '../shell/scene.ts';

/** Registers modules, gives each one only what it asked for, and runs the session of the ride in progress. */
const modules = new Map<string, Module>();
let open: Module | null = null;

function guard<T>(m: Module, what: string, f: () => T): T | undefined {
  try { return f(); } catch (e) { console.error(`module ${m.id} ${what}: ${e instanceof Error ? e.stack : e}`); return undefined; }
}

function apiFor(m: Module): Api {
  const key = (k: string) => `mod_${m.id}_${k}`, api: Api = { state: () => legacy.state(), rider: () => legacy.rider(), home: () => legacy.show('home') };
  if (m.needs.includes('history')) api.history = { list: () => legacy.rides().filter(r => !r.sim), load: id => json<RideDoc>(bike.ride(String(id))) };
  if (m.needs.includes('storage')) api.storage = { get: k => bike.pref(key(k)), set: (k, v) => bike.setPref(key(k), v) };
  if (m.needs.includes('start')) api.start = (name, cfg) => {
    if (!m.session) throw new Error('no session to start');
    const r = legacy.rider();
    legacy.startWith({ name, ftp: r.ftp, kg: r.kg, user: r.id, session: { id: m.id, v: m.session.version, cfg } });
  };
  return api;
}

export function register(m: Module): void {
  if (!/^[a-z0-9-]+$/.test(m.id) || modules.has(m.id)) throw new Error(`bad or repeated module id: ${m.id}`);
  modules.set(m.id, m);
}

const all = () => [...modules.values()], refresh = () => { chrome(legacy.screen(), !!legacy.state().ride, all(), open?.id ?? '', music.playing()); music.screenChanged(); };
function close(): void { const m = open; if (!m) return; open = null; guard(m, 'close', () => m.close?.()); el('#modBody').innerHTML = ''; }
function launch(id: string): void {
  const m = modules.get(id); if (!m) return;
  close(); legacy.show('mod'); el('#modTitle').textContent = m.name; open = m; refresh();
  guard(m, 'open', () => m.open(el('#modBody'), apiFor(m)));
}

/* ---- the running session ---- */
let run: { ride: number; id: string; runner: Runner<any, any> | null; sound: string } | null = null;

/** Takes in any seconds not seen yet. After a restart that is the whole ride so far. */
function catchUp(): void {
  let x = json<Since>(bike.since(run?.runner?.n ?? 0));
  if (!x) { run = null; return; }
  if (!run || run.ride !== x.id) {
    const s = json<{ id: string; v: number; cfg: unknown }>(bike.session()), m = s ? modules.get(s.id) : undefined;
    run = { ride: x.id, id: s?.id ?? '', runner: null, sound: '' };
    if (!m?.session || m.session.version !== s!.v) return;
    const session = m.session;
    run.runner = guard(m, 'session', () => new Runner(session, s!.cfg)) ?? null;
    x = json<Since>(bike.since(0)); if (!x || !run.runner) return;
    feed(x); run.sound = run.runner?.frame().sound?.id ?? '';
    return;
  }
  if (run.runner) feed(x);
}
function feed(x: Since): void {
  const r = run!, m = modules.get(r.id)!;
  if (guard(m, 'step', () => { r.runner!.feed(x); return true; }) === undefined) r.runner = null;   // a broken session leaves a plain ride
}
function current(): Frame | undefined { const r = run; return r?.runner ? guard(modules.get(r.id)!, 'frame', () => r.runner!.frame()) : undefined; }

/** Once a second from RideService, also while another app is in front. */
function tick(): void {
  catchUp();
  const f = current(); if (!f || !run) return;
  if (f.hud) bike.hud(f.hud.value, f.hud.label);
  if (f.sound && f.sound.id !== run.sound) { run.sound = f.sound.id; const [a, b] = { good: [784, 1175], bad: [440, 330], mark: [660, 660] }[f.sound.kind] as [number, number]; legacy.beep(a); setTimeout(() => legacy.beep(b), 160); }
}

/** After every refresh of the ride screen. race: what a race against one saved ride wants to show. */
function draw(state: LiveState, race: Frame | undefined): void { catchUp(); drawRide(state, current() ?? race); }

/** Lines for the summary of a session ride, worked out again from the saved samples. */
function result(o: RideDoc): string[] {
  const m = o.session ? modules.get(o.session.id) : undefined, s = m?.session;
  if (!m || !s || s.version !== o.session!.v || !o.session!.cfg) return [];
  return guard(m, 'result', () => { const r = new Runner(s, o.session!.cfg); r.feed(o); return r.result().map(esc); }) ?? [];
}

/* ---- heart-rate device ---- */
let search = 0;
function heart(): void {
  legacy.sheet(`<h2>${esc(legacy.rider().name)}'s heart rate</h2><p>Strap: wet it and put it on. Pixel Watch: swipe down, tap Connected Fitness, then Connect. Then tap it here.</p><div id="hrList"></div><div class="row">${legacy.state().hrDev ? `<button class="btn" data-os="unlink">Unlink</button>${legacy.state().hrOn === false ? '<button class="btn" data-os="hron">Turn on</button>' : '<button class="btn" data-os="hroff">Turn off</button>'}` : ''}<button class="btn main" data-do="close">Close</button></div>`);
  bike.hrSearch(true);
  const list = () => {
    const d = (json<{ addr: string; name: string; rssi: number }[]>(bike.hrFound()) ?? []).sort((a, b) => b.rssi - a.rssi), box = document.querySelector('#hrList');
    if (box) box.innerHTML = d.map(x => `<button class="rv press" data-os="link" data-dev="${esc(x.addr + '|' + x.name)}"><div><b>${esc(x.name)}</b><span>${x.rssi > -65 ? 'Close by' : 'Farther away'}</span></div></button>`).join('') || '<p>Looking\u2026</p>';
  };
  list(); search = window.setInterval(list, 1000);
}
const link = (v: string) => { bike.hr(true); bike.setPref('hrdev_' + legacy.rider().id, v); legacy.sheet(); };

function backupLine(): string {
  const b = json<{ on: boolean; at: number; error: string; pending: number }>(bike.backup());
  if (!b?.on) return 'Rides are only on this bike. Backup is not set up.';
  const when = b.at ? new Date(b.at).toLocaleString([], { month: 'short', day: 'numeric', hour: 'numeric', minute: '2-digit' }) : 'never';
  return b.pending ? `${b.pending} ride${b.pending > 1 ? 's' : ''} waiting for backup. Last backup: ${when}.` : `All rides backed up. Last backup: ${when}.`;
}

document.addEventListener('click', e => {
  const t = (e.target as Element).closest<HTMLElement>('[data-mod],[data-os]'); if (!t) return;
  if (t.dataset.mod) launch(t.dataset.mod); else if (t.dataset.os === 'music') music.open(); else if (t.dataset.os === 'video') { legacy.sheet(); video.open(); } else if (t.dataset.os === 'streak') { legacy.sheet(); calendar.open(); } else if (t.dataset.os === 'link') link(t.dataset.dev!); else if (t.dataset.os === 'unlink') link(''); else if (t.dataset.os === 'hroff') { bike.hr(false); legacy.sheet(); } else if (t.dataset.os === 'hron') { bike.hr(true); legacy.sheet(); }
});

export const os = {
  tick, draw, result, heart, backupLine,
  home: () => { home(all()); refresh(); }, chrome: refresh,
  tiles: () => all().filter(m => !legacy.state().ride || !m.session).map(m => `<button class="app press" data-mod="${m.id}"><span class="sys">${moduleIcon(m)}</span><div>${esc(m.name)}</div></button>`).join(''),
  left: (screen: string) => { if (screen !== 'mod') close(); if (screen !== 'ride') park(); },
  sheetChanged: () => { if (search) { clearInterval(search); search = 0; bike.hrSearch(false); } },
  music: (s: music.State) => { music.state(s); video.changed(); }, musicItems: music.items, videoItems: video.items, mediaBack: () => legacy.screen() === 'video' ? video.back() : music.back(), powerCard: music.powerCard, streak: calendar.count, start: () => { scene.build(); music.start(refresh); },
  data: (s: LiveState) => { live(s); scene.turn(s.live ? s.c : 0, legacy.screen() === 'home'); music.live(s); const m = open; if (m?.data) guard(m, 'data', () => m.data!(s)); },
};
