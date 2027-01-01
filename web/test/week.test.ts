import { test } from 'node:test';
import assert from 'node:assert/strict';
import { headline } from '../src/shell/week.ts';

test('the home headline fits the week', () => {
  const h = (...a: [number, number, number]) => headline(...a).join(' ');
  assert.equal(h(0, 4, -1), 'Your first ride starts here');
  assert.equal(h(0, 4, 9), 'Nine days off, fresh legs');
  assert.equal(h(3, 4, 0), 'Three down, one to go');
  assert.equal(h(4, 4, 1), 'Four of four, goal done');
  assert.equal(h(6, 4, 0), 'Six rides, two over goal');
  assert.equal(h(0, 4, 23), '23 days off, fresh legs');
});
