/** Folders and search results of a media app, asked for once and then kept. Used for Metrolist and NewPipe. */
export interface Item { id: string; title: string; sub: string; art: string; song: boolean }

export class Lists {
  private got = new Map<string, Item[] | null>(); private since = new Map<string, number>(); private asked = new Map<string, number>();
  private ask: (id: string) => void; private changed: () => void;
  constructor(ask: (id: string) => void, changed: () => void) { this.ask = ask; this.changed = changed; }

  /** undefined: on its way. null: it did not work. */
  want(id: string): Item[] | null | undefined {
    if (!this.asked.has(id)) { this.asked.set(id, setTimeout(() => this.items(id, null), 25000) as unknown as number); this.ask(id); }
    return this.got.get(id);
  }
  /** An answer. No id: the library did not open, so nothing that was asked will come. */
  items(id: string | null, list: Item[] | null): void {
    if (id === null) { for (const [k] of this.asked) if (!this.got.has(k)) this.items(k, null); return; }
    clearTimeout(this.asked.get(id));
    if (list || !this.got.get(id)) this.got.set(id, list);
    this.since.set(id, Date.now()); this.changed();
  }
  /** Ask again next time. What is there stays on screen until the answer comes. */
  forget(id: string): void { clearTimeout(this.asked.get(id)); this.asked.delete(id); }
  drop(id: string): void { this.got.delete(id); this.forget(id); }
  /** Forgets lists older than this many ms, and drops the ones that failed or were empty. */
  stale(age: number, which: (id: string) => boolean = () => true): void {
    for (const [id, l] of this.got) if (which(id)) { if (!l?.length) this.drop(id); else if (Date.now() - (this.since.get(id) ?? 0) >= age) this.forget(id); }
  }
  find(id: string): Item | undefined { for (const l of this.got.values()) { const i = l?.find(x => x.id === id); if (i) return i; } return undefined; }
}
