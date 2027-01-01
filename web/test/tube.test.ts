import { test } from 'node:test';
import assert from 'node:assert/strict';
import { clip, clips, favourites } from '../src/shell/tube.ts';

const P = '//org.schabi.newpipe/', pic = (v: string) => `https://i.ytimg.com/vi/${v}/hq720.jpg?x=1`;
const item = (id: string, art = '', sub = 'A') => ({ id: P + id, title: 'T', sub, art, song: true });
test('addresses come from the id, or from the picture', () => {
  assert.equal(clip(item('item/stream/0?url=https%3A%2F%2Fwww.youtube.com%2Fwatch%3Fv%3Dabc'))!.url, 'https://www.youtube.com/watch?v=abc');
  assert.equal(clip(item('history/12', pic('dQw4w9WgXcQ')))!.url, 'https://www.youtube.com/watch?v=dQw4w9WgXcQ');
  assert.equal(clip(item('item/channel/0?url=https%3A%2F%2Fwww.youtube.com%2Fchannel%2FUC1'))!.kind, 'CHANNEL');
  assert.equal(clip(item('history/12')), null);
  assert.equal(clip(item('item/stream/1?url=https%3A%2F%2Fsoundcloud.com%2Fx')), null);
  assert.equal(clip(item('item/stream/0?url=%E0%A4%A')), null);
});
test('a video seen twice shows once', () => assert.equal(clips([item('history/1', pic('aaaaaaaaaaa')), item('history/2', pic('aaaaaaaaaaa')), item('history/3', pic('bbbbbbbbbbb'))]).length, 2));
test('favourite channels', () => {
  const c = (by: string) => ({ kind: 'STREAM' as const, url: '', title: '', by, art: '' });
  assert.deepEqual(favourites([c('A'), c('B'), c('B'), c('C'), c('A'), c('B')]), ['B', 'A']);
});
