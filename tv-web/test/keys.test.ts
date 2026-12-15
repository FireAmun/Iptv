import { test } from 'node:test';
import assert from 'node:assert/strict';
import { actionForKey, nextIndex } from '../src/keys.ts';
import { TEST_STREAMS, playableUrl } from '../src/streams.ts';

test('LG remote keys map to actions', () => {
  assert.equal(actionForKey(38), 'up');
  assert.equal(actionForKey(40), 'down');
  assert.equal(actionForKey(13), 'ok');
  assert.equal(actionForKey(461), 'back');
  assert.equal(actionForKey(27), 'back');
  assert.equal(actionForKey(415), 'play');
  assert.equal(actionForKey(65), null);
});

test('focus stops at both ends of the list', () => {
  assert.equal(nextIndex(0, 3, 'up'), 0);
  assert.equal(nextIndex(0, 3, 'down'), 1);
  assert.equal(nextIndex(2, 3, 'down'), 2);
  assert.equal(nextIndex(5, 3, 'ok'), 2);
  assert.equal(nextIndex(0, 0, 'down'), -1);
});

test('only http and https links can be played', () => {
  assert.equal(playableUrl('  http://example.test/live.ts '), 'http://example.test/live.ts');
  assert.equal(playableUrl('https://example.test/a.m3u8'), 'https://example.test/a.m3u8');
  assert.equal(playableUrl('file:///etc/passwd'), null);
  assert.equal(playableUrl('javascript:alert(1)'), null);
  assert.equal(playableUrl('http://'), null);
});

test('every test stream has a link that the player accepts', () => {
  for (const stream of TEST_STREAMS) assert.equal(playableUrl(stream.url), stream.url, stream.title);
  assert.ok(TEST_STREAMS.some((stream) => stream.url.startsWith('http://')));
  assert.ok(TEST_STREAMS.some((stream) => stream.url.endsWith('.ts')));
});
