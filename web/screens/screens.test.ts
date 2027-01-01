import assert from 'node:assert/strict';
import { spawn, type ChildProcess } from 'node:child_process';
import { after, before, describe, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { chromium, type Browser, type Page } from 'playwright-core';

// The real screens in a browser, on the pretend bike of sim/bike.js. Needs the bundle: scripts/build.sh makes it first.
// Chromium crashes under Rosetta and qemu without these flags.
const args = ['--no-zygote', '--in-process-gpu', '--disable-gpu', '--js-flags=--no-opt --no-sparkplug --no-maglev', '--disable-features=V8Sandbox,PartitionAllocBackupRefPtr'];
let browser: Browser, server: ChildProcess, base = '';

before(async () => {
  server = spawn('python3', [fileURLToPath(new URL('../../sim/serve.py', import.meta.url)), '0'], { stdio: ['ignore', 'pipe', 'ignore'] });
  base = await new Promise((ok, no) => { server.once('error', no); server.once('exit', c => no(new Error(`sim/serve.py stopped: ${c}`))); server.stdout!.on('data', d => { const m = /http:\S+/.exec(String(d)); if (m) ok(m[0]); }); });
  browser = await chromium.launch({ args });
});
after(async () => { await browser?.close(); server?.kill(); });

/** Opens the app the size of the bike's page, and fails if anything in it throws. */
async function app(query: string, run: (p: Page) => Promise<void>) {
  const c = await browser.newContext({ viewport: { width: 1280, height: 720 } }), p = await c.newPage(), errors: string[] = [];
  p.setDefaultTimeout(15000);
  p.on('pageerror', e => errors.push(e.message)); p.on('console', m => { if (m.type() === 'error') errors.push(m.text()); });
  try { await p.goto(`${base}/?shot=1&${query}`); await p.waitForSelector('#home [data-do=free]', { state: 'attached' }); await run(p); assert.deepEqual(errors, []); } finally { await c.close(); }
}
const tap = (p: Page, s: string) => p.locator(s).first().evaluate(e => (e as HTMLElement).click());
const sim = (p: Page, v: object) => p.evaluate(x => { Object.assign((window as unknown as { SIM: object }).SIM, x); }, v);
const rides = (p: Page) => p.evaluate(() => JSON.parse((window as unknown as { Bike: { rides(): string } }).Bike.rides()).length as number);
const shown = (p: Page, text: string) => p.waitForFunction(t => document.body.innerText.toLowerCase().includes(t.toLowerCase()), text);

const SCREENS: Record<string, string[]> = {
  workouts: ['[data-tab=workouts]'], watch: ['[data-tab=watch]'], rides: ['[data-do=hist]'], summary: ['[data-do=hist]', '.ride'], progress: ['[data-do=hist]', '#hist [data-do=week]'],
  streak: ['[data-os=streak]'], music: ['#nav [data-os=music], #mini [data-os=music]'], videos: ['[data-os=video]'], gauges: ['[data-mod=gauges]'], pack: ['[data-mod=pack]'], riders: ['[data-do=riders]'], account: ['[data-do=account]'], fitness: ['[data-do=fitness]'], 'bike settings': ['[data-do=bikeSettings]'],
};
// Four at a time: pages start slowly without the browser's fast JavaScript.
describe('screens', { concurrency: 4 }, () => {
for (const [name, taps] of Object.entries(SCREENS)) test(`${name} opens`, () => app('seed=1', async p => {
  const look = () => p.evaluate(() => document.body.innerText);
  for (const s of taps) { const was = await look(); await tap(p, s); await p.waitForFunction(w => document.body.innerText !== w, was); }
}));

test('a ride counts, survives a lost link and is saved', () => app('rpm=85&speed=20', async p => {
  assert.equal(await rides(p), 0);
  await tap(p, '[data-do=free]');
  await p.waitForFunction(() => Number(document.querySelector('#dW')?.textContent) > 0 && document.querySelector('#dC')?.textContent === '85');
  await sim(p, { live: false }); await shown(p, 'Waiting for the bike sensors');
  await sim(p, { live: true }); await p.waitForFunction(() => JSON.parse((window as unknown as { Bike: { state(): string } }).Bike.state()).ride.t >= 90);
  await tap(p, '[data-do=end]'); await tap(p, '[data-do=finish]');
  await p.waitForFunction(() => document.querySelector('#sum')?.textContent);
  assert.equal(await rides(p), 1);
}));
test('a ride under a minute is not saved', () => app('rpm=85', async p => {
  await tap(p, '[data-do=free]'); await p.waitForTimeout(1500); await tap(p, '[data-do=end]'); await tap(p, '[data-do=finish]');
  assert.equal(await rides(p), 0);
}));
test('the resistance button moves one level', () => app('', async p => {
  await tap(p, '[data-do=free]'); await p.waitForFunction(() => !document.querySelector<HTMLButtonElement>('[data-nudge="1"]')!.disabled);
  await p.locator('[data-nudge="1"]').evaluate(e => { for (const t of ['pointerdown', 'pointerup']) e.dispatchEvent(new PointerEvent(t, { bubbles: true })); });   // at once, or it counts as holding
  await p.waitForFunction(() => (window as unknown as { SIM: { res: number } }).SIM.res !== 35); await p.waitForTimeout(700);
  assert.equal(await p.evaluate(() => (window as unknown as { SIM: { res: number } }).SIM.res), 36);
}));
test('the pretend bike gives about the power of the real one', () => app('', async p => {
  for (const [rpm, res, real] of [[90, 15, 23], [80, 30, 55], [90, 35, 109], [80, 46, 156], [40, 55, 79]] as const) {   // averages from test/captures/full-ride.txt
    await sim(p, { rpm, res });
    const w = await p.evaluate(() => JSON.parse((window as unknown as { Bike: { state(): string } }).Bike.state()).w as number);
    assert.ok(Math.abs(w - real) <= 15, `${rpm} rpm at ${res}: ${w} W, on the bike ${real} W`);
  }
}));
});
