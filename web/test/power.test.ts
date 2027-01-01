import test from 'node:test';
import assert from 'node:assert/strict';
import type { RideSummary } from '../src/kernel/types.ts';
import { from, powerSong, powerSongs, shuffle } from '../src/shell/power.ts';

const song = (id: string, best: number) => ({ at: 0, n: 200, id, title: id, artist: '', avg: 100, best });
const ride = (id: number, avgW: number, ...songs: ReturnType<typeof song>[]) => ({ id, avgW, songs }) as unknown as RideSummary;

test('a ride without music, or only with bits of songs, has no power song', () => {
  assert.equal(powerSong({}), undefined); assert.equal(powerSong({ songs: [song('a', 0)] }), undefined);
  assert.deepEqual(powerSongs([ride(1, 100), { id: 2, avgW: 100 } as RideSummary, ride(3, 0, song('a', 0))]), []);
});
test('every ride brings its best song, and others only when they were well above average', () => {
  const l = powerSongs([ride(1, 150, song('a', 140), song('b', 155)), ride(2, 100, song('c', 120), song('d', 105), song('e', 180))]);
  assert.deepEqual(l.map(s => s.id), ['e', 'b', 'c']);
});
test('a song ridden twice appears once, with its best ride', () => {
  assert.deepEqual(powerSongs([ride(1, 100, song('a', 150)), ride(2, 100, song('a', 190)), ride(3, 100, song('a', 170))]).map(s => [s.best, s.ride]), [[190, 2]]);
});
test('playing from a song, and shuffling, keep every song', () => {
  assert.deepEqual(from(['a', 'b', 'c'], 'b'), ['b', 'c', 'a']); assert.deepEqual(from(['a', 'b'], 'x'), ['a', 'b']);
  assert.deepEqual(shuffle(['a', 'b', 'c', 'd']).sort(), ['a', 'b', 'c', 'd']);
});
