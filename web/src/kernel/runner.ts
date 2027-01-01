import type { Frame, Sample, Session } from './types.ts';

export interface Columns { w: number[]; c: number[]; r: number[]; h: number[] }

/** Plays one ride through a session. Feeding it all samples at once or one by one gives the same state. */
export class Runner<C, S> {
  state: S;
  n = 0;
  private session: Session<C, S>;
  private cfg: C;
  constructor(session: Session<C, S>, cfg: C) { this.session = session; this.cfg = cfg; this.state = session.init(cfg); }
  feed(x: Columns): void {
    for (let i = 0; i < x.w.length; i++) { const s: Sample = { w: x.w[i]!, c: x.c[i] ?? 0, r: x.r[i] ?? 0, h: x.h[i] ?? 0 }; this.state = this.session.step(this.state, s, this.cfg); this.n++; }
  }
  frame(): Frame { return this.session.frame(this.state, this.cfg); }
  result(): string[] { return this.session.result(this.state, this.cfg); }
}
