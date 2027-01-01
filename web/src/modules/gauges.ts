import type { Api, LiveState, Module } from '../kernel/types.ts';

let el: HTMLElement | null = null, api: Api, seen: [number, number][] = [];
const CELLS = [['w', 'watts'], ['avg', '30 sec average'], ['wkg', 'watts per kg'], ['c', 'cadence'], ['r', 'resistance'], ['hr', 'heart rate']] as const;

export const gauges: Module = {
  id: 'gauges', name: 'Gauges', icon: '<path d="M4 17a8 8 0 1 1 16 0M12 17l4-6"/>', needs: [],
  open(root, a) { el = root; api = a; seen = []; el.innerHTML = `<div class="big4">${CELLS.map(([k, t]) => `<div><b data-v="${k}">–</b><span>${t}</span></div>`).join('')}</div>`; },
  data(s: LiveState) {
    const now = Date.now(); if (s.live) seen.push([now, s.w]); seen = seen.filter(x => now - x[0] < 30000);
    const avg = seen.reduce((t, x) => t + x[1], 0) / (seen.length || 1), v: Record<string, string | number> = { w: s.w, avg: Math.round(avg), wkg: (avg / api.rider().kg).toFixed(1), c: s.c, r: s.r };
    for (const [k] of CELLS) el!.querySelector(`[data-v="${k}"]`)!.textContent = String(k === 'hr' ? s.hr || '–' : s.live ? v[k] : '–');
  },
  close() { el = null; seen = []; },
};
