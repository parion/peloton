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
  // Fitted to test/captures/full-ride.txt: about 10 W off on average between 15 and 60 resistance and 40 and 100 rpm, a guess beyond that
  const watts = () => bike.rpm ? Math.round(.000416 * bike.rpm ** 1.303 * bike.res ** 1.843) : 0;
  // The motor: the steps of ResLimiter.java (at most 90, +3 or -10 every half second), and a level about every 0.1 s like the real one
  const motor = { want: -1, sent: -1, at: 0 }, still = () => { motor.want = motor.sent = -1; };
  setInterval(() => {
    if (!bike.live) return still();
    const now = Date.now();
    if (motor.want >= 0 && (motor.sent < 0 || now - motor.at >= 500)) {
      const from = motor.sent >= 0 && now - motor.at < 2000 ? motor.sent : bike.res;
      motor.sent = motor.want > from ? Math.min(motor.want, from + 3) : Math.max(motor.want, from - 10); motor.at = now;
      if (motor.sent === motor.want) motor.want = -1;
    }
    if (motor.sent >= 0 && now - motor.at < 2000) bike.res += Math.sign(motor.sent - bike.res);
  }, 100);
  const avg = a => a.length ? a.reduce((x, y) => x + y, 0) / a.length : 0;
  const sum = r => { const h = r.h.filter(Boolean); return { id: r.id, name: r.name, t: r.w.length, kj: r.w.reduce((a, b) => a + b, 0) / 1000, m: r.m, avgW: avg(r.w), maxW: Math.max(0, ...r.w), avgC: avg(r.c), avgHr: avg(h), maxHr: Math.max(0, ...h), ftp: r.ftp, user: r.user, kg: r.kg }; };
  const kcal = o => { const s = get('pref:sex_' + o.user), rest = .00492 * 3.5 * o.kg * o.t / 60, f = (a, b) => a * 6.12 * o.kj * 1000 / 60 + b * o.t / 60, m = f(1.9, 260), w = f(1.6, 205); return { ...o, kcal: .00492 * (s === 'm' ? m : s === 'f' ? w : (m + w) / 2) + rest, restKcal: rest }; };
  const step = r => { let t = r.w.length; for (let i = 0; i < r.steps.length; i++) { const s = r.steps[i]; if (t < s.d) return { i, left: s.d - t, d: s.d, target: Math.round(r.ftp * (s.a + (s.b - s.a) * t / s.d) / 100), rpm: s.rpm, cue: s.cue }; t -= s.d; } };
  const full = r => ({ ...sum(r), v: 2, ...(r.session && { session: r.session }), w: r.w, c: r.c, r: r.r, h: r.h, steps: r.steps, ...(r.songs?.length && { songs: r.songs.map(s => { const w = r.w.slice(s.at, s.at + s.n); let best = 0; for (let i = 60; i <= w.length; i++) best = Math.max(best, avg(w.slice(i - 60, i))); return { ...s, avg: Math.round(avg(w)), best: Math.round(best) }; }) }) });
  setInterval(() => { if (!ride || ride.paused || !bike.live) return; ride.still = !bike.rpm; if (ride.still) return; const w = watts(); ride.w.push(w); ride.c.push(bike.rpm); ride.r.push(bike.res); ride.h.push(hrOn ? bike.hr : 0); ride.m += speed(w, ride.kg + 9); const g = !held && !tv && SONGS[at], l = ride.songs[ride.songs.length - 1]; if (g) { if (l?.id === g.id && l.at + l.n === ride.w.length - 1) l.n++; else ride.songs.push({ at: ride.w.length - 1, n: 1, id: g.id, title: g.title, artist: g.sub }); } window.PelotonOS?.tick(); }, 1000 / rate);
  const note = (...a) => console.log('[bike]', ...a);
  const tile = (pkg, name) => ({ pkg, name, icon: 'rouvy.svg' });
  // A pretend player. ?music=off starts with nothing playing, ?music=none without Metrolist
  const art = (i, t) => 'data:image/svg+xml,' + encodeURIComponent(`<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 200"><rect width="200" height="200" fill="hsl(${i * 47 % 360} 55% 42%)"/><circle cx="${60 + i * 31 % 90}" cy="${60 + i * 17 % 70}" r="46" fill="hsl(${(i * 47 + 40) % 360} 80% 68%)"/><path d="M0 200L70 ${110 + i * 13 % 40}L120 170L200 ${120 + i * 7 % 50}V200z" fill="hsl(${(i * 47 + 190) % 360} 45% 22%)"/></svg>`);
  const SONGS = ['Sierras', 'Bad Slushie', 'Long Way Up', 'A Very Long Song Title That Does Not Fit (Extended Mix)', 'Red Dirt', 'Low Sun', 'Headwind', 'Second Breath', 'Granny Gear'].map((title, i) => ({ id: 's' + i, title, sub: ['Cin City', 'Violet VA', 'The Washouts'][i % 3], art: art(i), song: true }));
  const LISTS = ['Climbing songs', "'90s Alternative", 'Country Hotlist', 'The Hit List', 'Feel-Good Classic Rock', "'00s Hip Hop", 'Desert drive', 'Slow burn', 'House for hills', 'Cool down'].map((title, i) => ({ id: 'l' + i, title, sub: ['YouTube Music', 'Mixed artists'][i % 2], art: art(i + 20), song: false }));
  const yt = (id, title, sub, i) => ({ id: 'auto:playlist:youtube:' + btoa('VL' + id), title, sub, art: art(i), song: false });
  const MIXES = [yt('LM', 'Liked Music', 'Auto playlist', 31), yt('RDTMAKa', 'Discover Mix', '', 33), yt('RDTMAKb', 'My Supermix', '', 36), yt('RDTMAKc', 'Late Night Grooves', '', 38), yt('RDTMAKd', 'Replay Mix', '', 41)], OWN = [yt('PLa', 'Power', 'You', 44), yt('PLb', 'Sweet Tunes', 'You', 46)];
  // Pretend videos: ?video=on starts with one playing, ?video=none has no NewPipe, ?video=new has an empty history
  const CLIPS = ['Riding the Stelvio in Summer 4K', '45 Minute Indoor Cycling Class with Climbs and a Very Long Title That Wraps', 'Whistler Top to Bottom', 'Paris-Roubaix: The Last Hour', 'Coast Road at Sunrise', 'Why Gravel Bikes Took Over', 'Dolomites Virtual Ride', 'Flow Trail POV'].map((title, i) => ({ title, sub: ['Alpine Rides', 'Spin Room', 'Alpine Rides', 'Race Archive'][i % 4], art: art(i + 50), song: true, yt: 'vid0000000' + i }));
  const clipAs = (c, id) => ({ ...c, id }), found = w => [...CLIPS.map(c => clipAs(c, '//org.schabi.newpipe/item/stream/0?url=' + encodeURIComponent('https://www.youtube.com/watch?v=' + c.yt + w.length))), ...(w.length < 12 ? [{ id: '//org.schabi.newpipe/item/channel/0?url=https%3A%2F%2Fwww.youtube.com%2Fchannel%2FUC1', title: 'Alpine Rides', sub: 'Rides in the Alps', art: art(70), song: true }] : [])];
  const seen = () => CLIPS.slice(0, 6).map((c, i) => clipAs({ ...c, art: c.art + '#/vi/' + c.yt + '/' }, '//org.schabi.newpipe/history/' + i)); let tv = Q.get('video') === 'on' ? CLIPS[0] : null;
  let at = Q.get('music') ? -1 : 0, from = Date.now() - 74e3, held = 0, vol = .4; const faves = new Set();
  const say = () => window.PelotonOS?.music(JSON.parse(music.music())), pos = () => held || Date.now() - from, jump = i => { at = (i + SONGS.length) % SONGS.length; from = Date.now(); held = 0; };
  const music = {
    music: () => { const s = tv || SONGS[at]; return JSON.stringify({ installed: Q.get('music') !== 'none', tube: Q.get('video') !== 'none', allowed: true, vol, ...(s && { song: { title: s.title, artist: s.sub, own: !tv, video: !!tv, app: tv ? 'org.schabi.newpipe' : 'com.metrolist.music', watch: !!tv, playing: !held, wait: false, dur: 198000, at: pos(), when: Date.now(), art: s.art, tint: ['#5f5125', '#24425f', '#5b2b4f'][at % 3], can: { next: true, prev: true, seek: true, TOGGLE_LIKE: faves.has(at) ? 'Remove from favorites' : 'Add to favorites' } } }) }); },
    musicDo: (what, arg) => { ({ play: () => { if (at < 0) at = 0; from = Date.now() - held; held = 0; }, pause: () => { held = pos(); }, next: () => jump(at + 1), prev: () => jump(at - 1), seek: () => { from = Date.now() - arg; if (held) held = +arg; }, id: () => jump(Math.max(0, SONGS.findIndex(s => s.id === arg))), list: () => jump(Math.max(0, SONGS.findIndex(s => s.id === JSON.parse(arg)[0]))), volume: () => { vol = Math.max(0, Math.min(1, vol + arg / 15)); }, TOGGLE_LIKE: () => { faves.has(at) ? faves.delete(at) : faves.add(at); } })[what]?.(); setTimeout(say, 80); },
    musicBrowse: id => setTimeout(() => PelotonOS.musicItems(id, id === 'auto:home' ? [...LISTS, ...MIXES] : id === 'auto:youtube-playlists' ? OWN : id === 'auto:history' ? SONGS.slice(0, 8) : id[0] === 'l' || id.startsWith('auto:playlist:') ? [{ id: id + '/__shuffle__', title: 'Shuffle', sub: '', art: '', song: true }, ...SONGS] : []), 300),
    videoBrowse: id => setTimeout(() => PelotonOS.videoItems(id, id === 'history' ? Q.get('video') === 'new' ? [] : seen() : id === 'playlists' ? [{ id: '//org.schabi.newpipe/playlists/local/1', title: 'Hill days', sub: '', art: art(61), song: false }] : seen()), 300),
    videoFind: w => setTimeout(() => PelotonOS.videoItems('find:' + w, found(w)), 500), videoPlay: (l, i) => { const v = JSON.parse(l)[i]; note('NewPipe plays', v.url, 'of', JSON.parse(l).length); tv = CLIPS.find(c => c.title === v.title); from = Date.now(); held = 0; say(); }, videoPage: (...x) => note('NewPipe opens', ...x), videoBack: () => note('back to NewPipe'),
    musicFind: w => setTimeout(() => PelotonOS.musicItems('find:' + w, SONGS), 300), songArt: id => SONGS.find(s => s.id === id)?.art || '', musicAccess: () => note('open notification access'),
  };
  window.Bike = {
    state() {
      const on = bike.live, o = { live: on, error: on ? '' : 'Simulated link loss', w: on ? watts() : 0, c: on ? bike.rpm : 0, r: on ? bike.res : 0, mph: speed(watts(), (def.kg || 79.4) + 9) * 2.2369363, app: false, trainerOn: trainer, hrOn, hrDev: !!get('pref:hrdev_' + get('pref:user')), hr: hrOn ? bike.hr : 0, motor: on, want: on ? motor.want : -1 };
      if (ride) o.ride = { ...sum(ride), paused: ride.paused, still: ride.still, planned: ride.steps.reduce((a, s) => a + s.d, 0), last: ride.w[ride.w.length - 1] || 0, step: step(ride) };
      return JSON.stringify(o);
    },
    defaults: j => { def = JSON.parse(j); },
    begin: j => { if (!ride) ride = { id: Date.now(), name: 'Free ride', steps: [], ftp: 0, kg: 75, user: '', ...JSON.parse(j), w: [], c: [], r: [], h: [], songs: [], m: 0, paused: false, still: true }; return true; },
    hr: on => { hrOn = on; }, nudge: by => { if (bike.live) motor.want = Math.max(0, Math.min(90, (motor.want >= 0 ? motor.want : motor.sent >= 0 && Date.now() - motor.at < 2000 ? motor.sent : bike.res) + Math.sign(by))); }, trainer: on => { trainer = on; note('Wi-Fi trainer', on); },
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
    ...music,
    brightness: () => +get('brightness') || 80, setBrightness: v => put('brightness', v), brightnessAccess: () => note('open brightness access'),
    settings: () => note('open tablet settings'), open: p => { note('open', p); return true; }, nuvio: (t, id) => { note('Nuvio opens', t, id); return true; }, stream: () => false,
    photo: () => '', photoStart: () => '', photoStop() { }, photoRemove() { },
    apps: () => JSON.stringify([tile('org.schabi.newpipe', 'NewPipe'), tile('com.nuvio.app', 'Nuvio'), tile('com.amazon.kindle', 'Amazon Kindle'), tile('com.android.settings', 'Settings')]),
  };
  /** Twelve made-up rides for the current rider, spread over two months. */
  function seed() {
    const a = {}, user = get('pref:user') || 'r1';
    for (let i = 0; i < 12; i++) {
      const id = Date.now() - [1, 2, 4, 7, 9, 13, 18, 25, 31, 38, 47, 60][i] * 864e5 - i * 3e6, base = 120 + (i * 37 % 12) * 5, n = 1230 + i * 60 % 700;
      const w = Array.from({ length: n }, (_, t) => Math.round(base + 25 * Math.sin(t / 90 + i) + 12 * Math.sin(t / 11)));
      a[id] = full({ id, name: 'Free ride', user, ftp: 180, kg: 79.4, steps: [], w, c: w.map(() => 85), r: w.map(() => 40), h: w.map(() => 0), songs: [0, 1, 2, 3].map(k => ({ at: k * 240, n: 240, ...(({ id, title, sub }) => ({ id, title, artist: sub }))(SONGS[(i * 2 + k) % SONGS.length]) })), m: w.reduce((m, p) => m + speed(p, 88.4), 0) });
    }
    store(a);
  }
  if (Q.has('seed') && get('rides') === '') seed();
  bike.bar = document.createElement('span');
  addEventListener('DOMContentLoaded', () => {
    const d = document.createElement('div');
    d.style.cssText = 'position:fixed;right:8px;bottom:112px;flex-direction:column;z-index:999;background:#000c;color:#fff;padding:8px 12px;border-radius:8px;font:13px sans-serif;display:flex;gap:12px;align-items:center';
    d.innerHTML = '<b>SIM</b>' + [['rpm', 0, 130], ['res', 0, 100], ['hr', 0, 200]].map(([k, a, b]) => `<label>${k} <input type="range" data-sim="${k}" min="${a}" max="${b}" value="${bike[k]}" style="width:90px"> <span>${bike[k]}</span></label>`).join('') + '<label><input type="checkbox" checked data-live> linked</label>';
    d.addEventListener('input', e => { const t = e.target; if (t.dataset.sim) { if (t.dataset.sim === 'res') still(); bike[t.dataset.sim] = +t.value; t.nextElementSibling.textContent = t.value; } else bike.live = t.checked; });
    const s = document.createElement('button'); s.textContent = 'Sample history'; s.style.textDecoration = 'underline'; s.onclick = () => { seed(); location.reload(); };
    d.append(s, bike.bar); if (!Q.has('shot')) document.body.append(d);
    // ?click=sel1|sel2 taps through screens by itself, for screenshots
    (Q.get('click') || '').split('|').filter(Boolean).forEach((c, i) => setTimeout(() => { const e = document.querySelector(c); if (e) e.click(); else console.error('nothing to click: ' + c); }, 800 + i * 400));
  });
})();
