/* A pretend bike for the browser. Implements the same window.Bike methods as Bridge in MainActivity.java.
   Keep the two in step: a method added there needs a twin here. Data lives in this browser's localStorage. */
(() => {
  const P = 'sim:', ls = localStorage, get = k => ls.getItem(P + k) || '', put = (k, v) => ls.setItem(P + k, v);
  const load = () => JSON.parse(get('rides') || '{}'), store = o => put('rides', JSON.stringify(o));
  const speed = (p, m) => { if (p <= 0) return 0; let lo = 0, hi = 30; for (let i = 0; i < 30; i++) { const v = (lo + hi) / 2; if (.005 * m * 9.81 * v + .5 * 1.2 * .32 * v ** 3 > p) hi = v; else lo = v; } return lo; };
  const bike = { rpm: 0, res: 35, hr: 0, live: true }; window.SIM = bike;
  const Q = new URLSearchParams(location.search), rate = +Q.get('speed') || 1;   // ?speed=20 runs rides twenty times faster
  if (Q.has('rpm')) bike.rpm = +Q.get('rpm');
  let ride = null, def = {}, hrOn = true, trainer = false;
  const watts = () => bike.rpm ? Math.round(bike.rpm * (bike.res ** 1.6) / 160) : 0;   // rough shape only, not the real power curve
  const avg = a => a.length ? a.reduce((x, y) => x + y, 0) / a.length : 0;
  const sum = r => { const h = r.h.filter(Boolean); return { id: r.id, name: r.name, t: r.w.length, kj: r.w.reduce((a, b) => a + b, 0) / 1000, m: r.m, avgW: avg(r.w), maxW: Math.max(0, ...r.w), avgC: avg(r.c), avgHr: avg(h), maxHr: Math.max(0, ...h), ftp: r.ftp, user: r.user, kg: r.kg }; };
  const kcal = o => { const s = get('pref:sex_' + o.user), rest = .00492 * 3.5 * o.kg * o.t / 60, f = (a, b) => a * 6.12 * o.kj * 1000 / 60 + b * o.t / 60, m = f(1.9, 260), w = f(1.6, 205); return { ...o, kcal: .00492 * (s === 'm' ? m : s === 'f' ? w : (m + w) / 2) + rest, restKcal: rest }; };
  const step = r => { let t = r.w.length; for (let i = 0; i < r.steps.length; i++) { const s = r.steps[i]; if (t < s.d) return { i, left: s.d - t, d: s.d, target: Math.round(r.ftp * (s.a + (s.b - s.a) * t / s.d) / 100), rpm: s.rpm, cue: s.cue }; t -= s.d; } };
  const full = r => ({ ...sum(r), v: 2, ...(r.session && { session: r.session }), w: r.w, c: r.c, r: r.r, h: r.h, steps: r.steps });
  setInterval(() => { if (!ride || ride.paused || !bike.live) return; ride.still = !bike.rpm; if (ride.still) return; const w = watts(); ride.w.push(w); ride.c.push(bike.rpm); ride.r.push(bike.res); ride.h.push(hrOn ? bike.hr : 0); ride.m += speed(w, ride.kg + 9); window.PelotonOS?.tick(); }, 1000 / rate);
  const note = (...a) => console.log('[bike]', ...a);
  const tile = (pkg, name) => ({ pkg, name, icon: 'rouvy.svg' });
  window.Bike = {
    state() {
      const on = bike.live, o = { live: on, error: on ? '' : 'Simulated link loss', w: on ? watts() : 0, c: on ? bike.rpm : 0, r: on ? bike.res : 0, mph: speed(watts(), (def.kg || 79.4) + 9) * 2.2369363, app: false, trainerOn: trainer, hrOn, hrDev: !!get('pref:hrdev_' + get('pref:user')), hr: hrOn ? bike.hr : 0, motor: on, want: -1 };
      if (ride) o.ride = { ...sum(ride), paused: ride.paused, still: ride.still, planned: ride.steps.reduce((a, s) => a + s.d, 0), last: ride.w[ride.w.length - 1] || 0, step: step(ride) };
      return JSON.stringify(o);
    },
    defaults: j => { def = JSON.parse(j); },
    begin: j => { if (!ride) ride = { id: Date.now(), name: 'Free ride', steps: [], ftp: 0, kg: 75, user: '', ...JSON.parse(j), w: [], c: [], r: [], h: [], m: 0, paused: false, still: true }; return true; },
    hr: on => { hrOn = on; }, nudge: by => { if (bike.live) bike.res = Math.max(0, Math.min(90, bike.res + Math.sign(by))); }, trainer: on => { trainer = on; note('Wi-Fi trainer', on); },
    toggle: () => { if (ride) ride.paused = !ride.paused; else Bike.begin(JSON.stringify(def)); },
    end: () => { const r = ride; ride = null; if (!r || r.w.length < 60) return '0'; const a = load(); a[r.id] = full(r); store(a); return '' + r.id; },
    trace: () => ride ? JSON.stringify(full(ride)) : 'null',
    rides: () => JSON.stringify(Object.values(load()).sort((a, b) => b.id - a.id).map(({ w, c, r, h, steps, ...o }) => kcal(o))),
    ride: id => { const o = load()[id]; return o ? JSON.stringify(kcal(o)) : 'null'; },
    remove: id => { const a = load(); delete a[id]; store(a); },
    since: n => ride ? JSON.stringify({ id: ride.id, w: ride.w.slice(n), c: ride.c.slice(n), r: ride.r.slice(n), h: ride.h.slice(n) }) : 'null',
    session: () => JSON.stringify(ride?.session ?? null), hud: (v, l) => { bike.bar.textContent = `bar: ${v} ${l}`; },
    hrSearch() { }, hrFound: () => JSON.stringify([{ addr: 'AA', name: 'Pixel Watch 2', rssi: -50 }, { addr: 'BB', name: 'Polar H10', rssi: -80 }]),
    backup: () => JSON.stringify({ on: false }),
    pref: k => get('pref:' + k), setPref: (k, v) => put('pref:' + k, v),
    settings: () => note('open tablet settings'), open: p => { note('open', p); return true; }, stream: () => false,
    photo: () => '', photoStart: () => '', photoStop() { }, photoRemove() { },
    apps: () => JSON.stringify([tile('org.schabi.newpipe', 'NewPipe'), tile('com.android.settings', 'Settings')]),
  };
  /** Twelve made-up rides for the current rider, spread over two months. */
  function seed() {
    const a = {}, user = get('pref:user') || 'r1';
    for (let i = 0; i < 12; i++) {
      const id = Date.now() - [1, 2, 4, 7, 9, 13, 18, 25, 31, 38, 47, 60][i] * 864e5 - i * 3e6, base = 120 + (i * 37 % 12) * 5, n = 1230 + i * 60 % 700;
      const w = Array.from({ length: n }, (_, t) => Math.round(base + 25 * Math.sin(t / 90 + i) + 12 * Math.sin(t / 11)));
      a[id] = full({ id, name: 'Free ride', user, ftp: 180, kg: 79.4, steps: [], w, c: w.map(() => 85), r: w.map(() => 40), h: w.map(() => 0), m: w.reduce((m, p) => m + speed(p, 88.4), 0) });
    }
    store(a);
  }
  if (Q.has('seed') && get('rides') === '') seed();
  bike.bar = document.createElement('span');
  addEventListener('DOMContentLoaded', () => {
    const d = document.createElement('div');
    d.style.cssText = 'position:fixed;right:8px;bottom:112px;flex-direction:column;z-index:999;background:#000c;color:#fff;padding:8px 12px;border-radius:8px;font:13px sans-serif;display:flex;gap:12px;align-items:center';
    d.innerHTML = '<b>SIM</b>' + [['rpm', 0, 130], ['res', 0, 100], ['hr', 0, 200]].map(([k, a, b]) => `<label>${k} <input type="range" data-sim="${k}" min="${a}" max="${b}" value="${bike[k]}" style="width:90px"> <span>${bike[k]}</span></label>`).join('') + '<label><input type="checkbox" checked data-live> linked</label>';
    d.addEventListener('input', e => { const t = e.target; if (t.dataset.sim) { bike[t.dataset.sim] = +t.value; t.nextElementSibling.textContent = t.value; } else bike.live = t.checked; });
    const s = document.createElement('button'); s.textContent = 'Sample history'; s.style.textDecoration = 'underline'; s.onclick = () => { seed(); location.reload(); };
    d.append(s, bike.bar); if (!Q.has('shot')) document.body.append(d);
    // ?click=sel1|sel2 taps through screens by itself, for screenshots
    (Q.get('click') || '').split('|').filter(Boolean).forEach((c, i) => setTimeout(() => { const e = document.querySelector(c); if (e) e.click(); else console.error('nothing to click: ' + c); }, 800 + i * 400));
  });
})();
