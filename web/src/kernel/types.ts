/** One recorded second. Seconds only count while the rider pedals. */
export interface Sample { w: number; c: number; r: number; h: number }

export interface RideSummary {
  id: number; v?: number; name: string; user: string; t: number; m: number; kj: number; kg: number; ftp: number;
  avgW: number; maxW: number; avgC: number; avgHr: number; maxHr: number; kcal: number; sim?: boolean;
  session?: { id: string; v?: number; cfg?: unknown };
  songs?: RideSong[];
}
/** n seconds of one song from second "at" on. best: its strongest full minute in watts, 0 when it was shorter than that. */
export interface RideSong { at: number; n: number; id: string; title: string; artist: string; avg: number; best: number }
export interface RideDoc extends RideSummary { w: number[]; c: number[]; r: number[]; h: number[] }

export interface Rider { id: string; name: string; ftp: number; kg: number; hrMax: number }

export interface LiveState { live: boolean; w: number; c: number; r: number; mph: number; hr: number; error?: string;
  /** motor: resistance can be set from the screen. want: the level it is moving to, or -1. app: ROUVY or Zwift is connected. */
  motor?: boolean; want?: number; app?: boolean; trainerOn?: boolean; hrOn?: boolean; hrDev?: boolean;
  ride?: {
    id: number; name: string; t: number; m: number; kj: number; avgW: number; ftp: number; paused: boolean; still: boolean; user: string;
    planned: number; step?: { target: number; rpm: number; cue: string; left: number };
  };
}

/** What a session shows right now. The engine draws it on the ride screen and the floating bar. */
export interface Frame {
  headline: string;
  detail: string;
  /** Seconds left, shown as the big clock. */
  left?: number;
  hud?: { value: string; label: string };
  /** Riders around you: metres ahead (+) or behind (-). */
  field?: { name: string; gap: number; out?: boolean; score?: number }[];
  /** Your own points, when the ride is scored on points instead of distance. */
  score?: number;
  /** Changes when something happens that deserves a sound. */
  sound?: { id: string; kind: 'good' | 'bad' | 'mark' };
}

/**
 * A ride played second by second. The engine rebuilds S by replaying every recorded sample after a crash, and again to
 * show the result months later. So step() must be pure: no clock, no randomness, no storage. Put anything random or
 * taken from history into the config, which is saved with the ride.
 */
export interface Session<C, S> {
  version: number;
  init(cfg: C): S;
  step(state: S, sample: Sample, cfg: C): S;
  frame(state: S, cfg: C): Frame;
  /** Short lines for the ride summary. */
  result(state: S, cfg: C): string[];
}

/** What a module may ask for. It only receives the matching part of Api. */
export type Need = 'history' | 'storage' | 'start';

export interface Api {
  state(): LiveState;
  rider(): Rider;
  home(): void;
  history?: { list(): RideSummary[]; load(id: number): RideDoc | null };
  storage?: { get(key: string): string; set(key: string, value: string): void };
  /** Starts a ride run by this module's session. */
  start?(name: string, cfg: unknown): void;
}

export interface Module {
  /** a-z, 0-9 and -. Never change it: saved rides and settings refer to it. */
  id: string;
  name: string;
  tagline?: string;
  /** Inside a 24 x 24 SVG. */
  icon?: string;
  needs: Need[];
  /** Session modules come first on the home screen and hide from the bar during a ride. */
  session?: Session<any, any>;
  open(el: HTMLElement, api: Api): void;
  data?(state: LiveState): void;
  close?(): void;
}
