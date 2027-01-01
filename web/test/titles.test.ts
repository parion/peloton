import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mixed, titles } from '../src/shell/titles.ts';

const meta = (id: string, type = 'series') => ({ id, type, name: 'N', poster: 'https://p/1', releaseInfo: '2013–' });
test('films and shows with IMDb ids', () => {
  assert.deepEqual(titles({ metas: [meta('tt1'), meta('kitsu:2'), meta('tt3', 'channel'), null] }), [{ id: 'series:tt1', title: 'N', sub: 'Series  ·  2013', art: 'https://p/1', song: true }]);
  assert.deepEqual(titles({ err: 'no' }), []);
});
test('in turn', () => assert.deepEqual(mixed(titles({ metas: [meta('tt1'), meta('tt2')] }), titles({ metas: [meta('tt3', 'movie')] })).map(i => i.id), ['series:tt1', 'movie:tt3', 'series:tt2']));
