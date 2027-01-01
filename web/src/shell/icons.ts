/** Switchback icons: 24 x 24, drawn with lines. index.html has copies of the ones it needs before any script runs. */
const SHAPES = {
  home: '<path d="M3.500 11.200L12 4l8.500 7.200M5.700 9.600V18.500a1.500 1.500 0 0 0 1.500 1.500h9.600a1.500 1.500 0 0 0 1.500-1.500V9.600M9.800 20v-5.500h4.400V20"/>',
  rides: '<path d="M3 18l5-7 4 4 8-10"/><path d="M15 5h5v5"/>',
  play: '<rect x="2.800" y="5" width="18.400" height="14" rx="4"/><path d="M10.200 9.200v5.600l4.800-2.800z" fill="currentColor"/>',
  apps: '<rect x="4" y="4" width="6.600" height="6.600" rx="2"/><rect x="13.400" y="4" width="6.600" height="6.600" rx="2"/><rect x="4" y="13.400" width="6.600" height="6.600" rx="2"/><circle cx="16.700" cy="16.700" r="3.300"/>',
  heart: '<path d="M12 20s-7.5-4.6-7.5-10A4.200 4.200 0 0 1 12 7.5 4.200 4.200 0 0 1 19.5 10c0 5.4-7.5 10-7.5 10z"/>',
  up: '<path d="M5 15l7-6 7 6"/>',
  down: '<path d="M5 9l7 6 7-6"/>',
  gear: '<path d="M4 7h7M17 7h3M4 17h3M13 17h7"/><circle cx="14" cy="7" r="2.8"/><circle cx="10" cy="17" r="2.8"/>',
  bike: '<circle cx="6" cy="16" r="3.8"/><circle cx="18" cy="16" r="3.8"/><path d="M6 16l4-7h6l2 7M10 9l3 7h-7M9 6.5h2.5M16 9l-.8-3H18"/>',
  pause: '<path d="M8.5 5.5v13M15.5 5.5v13" stroke-width="3"/>',
  go: '<path d="M8 5l11 7-11 7z" fill="currentColor"/>',
  flag: '<path d="M6 21V4.500c3-1.800 5.500 1.300 11.500-.3v8c-6 1.600-8.500-1.500-11.500.3"/>',
  note: '<path d="M9 18V5.5l10-2V16"/><circle cx="6.500" cy="18" r="2.500"/><circle cx="16.500" cy="16" r="2.500"/>',
  next: '<path d="M6 6l9 6-9 6z" fill="currentColor"/><path d="M18.500 6v12" stroke-width="2.600"/>',
  prev: '<path d="M18 6l-9 6 9 6z" fill="currentColor"/><path d="M5.500 6v12" stroke-width="2.600"/>',
  back: '<path d="M14.500 5l-7 7 7 7"/>',
  plus: '<path d="M12 6v12M6 12h12"/>',
  minus: '<path d="M6 12h12"/>',
  out: '<path d="M14 5h5v5M19 5l-8 8M10.500 6H7a2 2 0 0 0-2 2v9a2 2 0 0 0 2 2h9a2 2 0 0 0 2-2v-3.500"/>',
  full: '<path d="M9 4H4v5M15 4h5v5M9 20H4v-5M15 20h5v-5"/>',
  face: '<circle cx="12" cy="8.500" r="4"/><path d="M4.500 20c1-4 4-6 7.500-6s6.500 2 7.500 6"/>',
  flame: '<path d="M12 3c.5 3.500 5.800 5.800 5.800 11a5.800 5.800 0 0 1-11.600 0c0-2.200 1-3.800 2.200-5 .2 1.600.9 2.500 1.800 2.900C10 9 10.300 5.500 12 3z"/>',
  mount: '<path d="M2.500 19l6.500-11 4 6.500 2.500-3.500 6 8z"/><path d="M6.700 12l2.300 1.700 2.100-2.200"/><circle cx="17.500" cy="5.800" r="1.800"/>',
};
export type Icon = keyof typeof SHAPES;
export const line = (shape: string) => `<svg class="i" viewBox="0 0 24 24" aria-hidden="true">${shape}</svg>`;
export const icon = (name: Icon) => line(SHAPES[name]);
