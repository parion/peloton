/** The parts of app/assets/app.js the new code uses. Screens move out of app.js over time; this list should only shrink. */
import type { LiveState, RideSummary, Rider } from './types.ts';
import type { Columns } from './runner.ts';

/** s: [seconds, % of FTP at the start, % at the end, cadence, cue] */
export interface Workout { test?: [number, number]; name: string; sub: string; s: [number, number, number, number, string][] }

interface Bike {
  state(): string; ride(id: string): string; pref(k: string): string; setPref(k: string, v: string): void;
  since(n: number): string; session(): string; hud(value: string, label: string): void;
  open(pkg: string): boolean; nuvio(type: string, id: string): boolean; hr(on: boolean): void; hrSearch(on: boolean): void; hrFound(): string; backup(): string; nudge(by: number): void;
  music(): string; musicDo(what: string, arg: string): void; musicBrowse(id: string): void; musicFind(words: string): void; musicAccess(): void; songArt(id: string): string;
  videoBrowse(id: string): void; videoFind(words: string): void; videoPlay(list: string, i: number): void; videoPage(kind: string, url: string, title: string): void; videoBack(): void;
}
declare global { interface Window { Bike: Bike; PelotonOS: unknown } }
declare const S: LiveState;
declare const USERS: { id: string; name: string }[], W: Workout[], HZN: string[], ZN: string[];
declare const user: string, ftp: number, kg: number, hrMax: number, screen: string;
declare function U(): { name: string; photo: string };
declare function week(user: string): { n: number; min: number };
declare function goalOf(user: string): number;
declare function media(): object[];
declare function appBtn(app: object): string;
declare function profile(c: HTMLCanvasElement, w: Workout): void;
declare function zone(w: number, ftp: number): number;
declare function hzone(bpm: number, max: number): number;
declare function uRides(user: string): RideSummary[];
declare function show(screen: string): void;
declare function sheet(html?: string): void;
declare function openRide(id: number): void;
declare function beep(hz: number): void;
declare function startWith(ride: object): void;

export const bike = window.Bike;
export const json = <T>(s: string): T | null => { try { return JSON.parse(s) as T; } catch { return null; } };
export const esc = (s: unknown) => String(s).replace(/[&<>"]/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' })[c]!);
export const el = <T extends HTMLElement = HTMLElement>(s: string) => document.querySelector<T>(s)!;
export const legacy = {
  state: () => S, screen: () => screen, rider: (): Rider => ({ id: user, name: U().name, ftp, kg, hrMax }), rides: () => uRides(user), ridesOf: (u: string) => uRides(u), openRide: (id: number) => openRide(id),
  show: (s: string) => show(s), sheet: (h?: string) => sheet(h), beep: (hz: number) => beep(hz), startWith: (o: object) => startWith(o), esc,
  riders: () => USERS, photo: () => U().photo, week: (u: string) => week(u), goal: (u: string) => goalOf(u), workouts: () => W, profile: (c: HTMLCanvasElement, w: Workout) => profile(c, w),
  otherMedia: () => media().filter((a: { pkg?: string }) => a.pkg !== 'org.schabi.newpipe' && a.pkg !== 'com.metrolist.music').map(appBtn).join(''),
  hasApp: (pkg: string) => media().some((a: { pkg?: string }) => a.pkg === pkg),
  mediaTiles: () => media().map(appBtn).join('') || '<p class="note">No video apps yet.</p>',
  heartZone: (b: number) => HZN[hzone(b, hrMax)] ?? 'bpm', powerZone: (w: number, f: number) => { const z = zone(w, f); return (ZN[z < 0 ? 6 : z] ?? '').toLowerCase(); },
};
export type Since = Columns & { id: number };
