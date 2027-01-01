import test from 'node:test';
import assert from 'node:assert/strict';
import { listId, sortOut } from '../src/shell/mixes.ts';

const list = (yt: string, title: string) => ({ id: 'auto:playlist:youtube:' + Buffer.from(yt).toString('base64url'), title, sub: '', art: 'x', song: false });
const album = { id: 'auto:album:abc', title: 'Night Mix', sub: '', art: '', song: false };
const liked = list('VLLM', 'Liked Music'), discover = list('VLRDTMAK5uy_n-_1', 'Discover Mix'), moody = list('VLRDTMAK5uy_x', 'Late Night Grooves'), radio = list('VLRDCLAK5uy_y', 'Happy Mix');
const titles = (l: { title: string }[]) => l.map(i => i.title);

test('reads the YouTube id', () => { assert.equal(listId(discover.id), 'RDTMAK5uy_n-_1'); assert.equal(listId(album.id), ''); assert.equal(listId('auto:playlist:youtube:***'), ''); });
test('liked music first, then named mixes, then the others; the rest stays in order', () => {
  const o = sortOut([album, moody, discover, radio, liked], [], 1000);
  assert.deepEqual(titles(o.mixes), ['Liked Music', 'Discover Mix', 'Late Night Grooves']); assert.deepEqual(titles(o.rest), ['Night Mix', 'Happy Mix']);
  assert.deepEqual(o.keep, [{ id: discover.id, title: 'Discover Mix', seen: 1000 }]);
});
test('a named mix stays for a month when the home page leaves it out', () => {
  const kept = [{ id: discover.id, title: 'Discover Mix', seen: 0 }];
  assert.deepEqual(titles(sortOut([liked, moody], kept, 1000).mixes), ['Liked Music', 'Discover Mix', 'Late Night Grooves']);
  assert.deepEqual(titles(sortOut([liked], kept, 31 * 864e5).mixes), ['Liked Music']);
});
test('signed out there are no mixes', () => { assert.deepEqual(sortOut([album, radio], [{ id: discover.id, title: 'Discover Mix', seen: 0 }], 1).mixes, []); });
