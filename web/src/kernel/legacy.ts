/** The parts of app/assets/app.js the new code uses. Screens move out of app.js over time; this list should only shrink. */
import type { LiveState, RideSummary, Rider } from './types.ts';
import type { Columns } from './runner.ts';

interface Bike {
  state(): string; ride(id: string): string; pref(k: string): string; setPref(k: string, v: string): void;
  since(n: number): string; session(): string; hud(value: string, label: string): void;
  hr(on: boolean): void; hrSearch(on: boolean): void; hrFound(): string; backup(): string;
}
declare global { interface Window { Bike: Bike; PelotonOS: unknown } }
declare const S: LiveState & { hrOn?: boolean; hrDev?: boolean };
declare const user: string, ftp: number, kg: number, hrMax: number, screen: string;
declare function U(): { name: string };
declare function uRides(user: string): RideSummary[];
declare function show(screen: string): void;
declare function home(): void;
declare function sheet(html?: string): void;
declare function beep(hz: number): void;
declare function startWith(ride: object): void;

export const bike = window.Bike;
export const json = <T>(s: string): T | null => { try { return JSON.parse(s) as T; } catch { return null; } };
export const esc = (s: unknown) => String(s).replace(/[&<>"]/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' })[c]!);
export const el = <T extends HTMLElement = HTMLElement>(s: string) => document.querySelector<T>(s)!;
export const legacy = {
  state: () => S, screen: () => screen, rider: (): Rider => ({ id: user, name: U().name, ftp, kg, hrMax }), rides: () => uRides(user),
  show: (s: string) => show(s), home: () => home(), sheet: (h?: string) => sheet(h), beep: (hz: number) => beep(hz), startWith: (o: object) => startWith(o),
};
export type Since = Columns & { id: number };
