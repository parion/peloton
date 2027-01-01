import type { Module, RideDoc } from '../../kernel/types.ts';
import { esc } from '../../kernel/legacy.ts';
import { FORMATS, pack, type Format } from './logic.ts';
import { DRAW, candidates, drawFormat, plan } from './plan.ts';

const MINUTES = [10, 20, 30];

export const thePack: Module = {
  id: 'pack', name: 'The Pack', tagline: 'Race your own past rides', needs: ['history', 'storage', 'start'], session: pack,
  icon: '<circle cx="5" cy="15" r="2.500"/><circle cx="12" cy="9" r="2.500"/><circle cx="19" cy="15" r="2.500"/><path d="M3 20h18"/>',
  open(el, api) {
    const store = api.storage!, rider = api.rider(), all = api.history!.list(), loaded = new Map<number, RideDoc | null>();
    let min = +store.get('min') || 10, pick: Format | 'draw' = 'draw';
    const docs = () => candidates(all, rider.id, min * 60).map(r => { if (!loaded.has(r.id)) loaded.set(r.id, api.history!.load(r.id)); return loaded.get(r.id)!; }).filter(Boolean);
    const draw = () => {
      const d = docs(), preview = plan(d, rider, min * 60, 'race', Date.now()), first = !preview.rivals.length;
      const info = first ? FORMATS.baseline : pick === 'draw' ? { name: 'Surprise', rule: 'A different kind of race than last time.' } : FORMATS[pick];
      el.innerHTML = `<div class="packset"><div class="pcard glass"><div class="seg" role="group" aria-label="Length">${MINUTES.map(m => `<button data-min="${m}" aria-pressed="${m === min}">${m} min</button>`).join('')}</div>`
        + (first ? '' : `<div class="seg" role="group" aria-label="Kind of race">${(['draw', ...DRAW] as const).map(f => `<button data-fmt="${f}" aria-pressed="${f === pick}">${f === 'draw' ? 'Surprise' : FORMATS[f].name}</button>`).join('')}</div>`)
        + `<h2>${info.name}</h2><p>${info.rule}</p><button class="btn main" data-go>Start</button></div>`
        + (first ? '' : `<div class="pcard glass"><h2>Who you are up against</h2><ol>${preview.rivals.map(r => `<li><b>${esc(r.name)}</b><span>${(r.track[r.track.length - 1]! / 1609.34).toFixed(2)} mi</span></li>`).join('')}</ol></div>`) + '</div>';
      el.querySelectorAll<HTMLElement>('[data-min]').forEach(b => b.onclick = () => { min = +b.dataset.min!; store.set('min', String(min)); draw(); });
      el.querySelectorAll<HTMLElement>('[data-fmt]').forEach(b => b.onclick = () => { pick = b.dataset.fmt as Format | 'draw'; draw(); });
      el.querySelector<HTMLElement>('[data-go]')!.onclick = () => {
        const now = Date.now(), cfg = plan(d, rider, min * 60, pick === 'draw' ? drawFormat(store.get('last'), now) : pick, now);
        if (cfg.format !== 'baseline') store.set('last', cfg.format);
        api.start!(`The Pack: ${FORMATS[cfg.format].name.toLowerCase()}`, cfg);
      };
    };
    draw();
  },
};
