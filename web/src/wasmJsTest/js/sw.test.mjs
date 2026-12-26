// node --test web/src/wasmJsTest/js/sw.test.mjs
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { runInNewContext } from 'node:vm';

const worker = readFileSync(new URL('../../wasmJsMain/resources/sw.js', import.meta.url), 'utf8');

function register(scope, names) {
  const events = {};
  const origin = 'https://example.invalid';
  const opened = [];
  const self = {
    location: { origin },
    registration: scope ? { scope: origin + scope } : undefined,
    addEventListener: (name, listener) => { events[name] = listener; },
    clients: { claim: async () => {} },
  };
  const caches = {
    keys: async () => [...names],
    delete: async key => names.delete(key),
    open: async key => {
      opened.push(key);
      return { match: async path => path === 'index.html' ? key : undefined };
    },
    match: () => assert.fail('must not search unrelated origin caches'),
  };
  runInNewContext(worker, { self, caches, URL, fetch: async () => { throw Error('offline'); } });
  return {
    async activate() {
      let done;
      events.activate({ waitUntil: promise => { done = promise; } });
      assert.ok(done);
      await done;
    },
    navigate(path) {
      let response;
      events.fetch({
        request: { method: 'GET', mode: 'navigate', url: origin + path },
        respondWith: promise => { response = promise; },
      });
      return response;
    },
    opened,
  };
}

test('activation only removes older versions of this registration', async () => {
  const keep = ['xjtu-toolbox-shell-v1', 'xjtu-toolbox-shell-v2', 'xjtu-toolbox-shell-v0-backup',
    'other-app-offline', 'xjtu-toolbox-shell:/app/:v1', 'xjtu-toolbox-shell:/else/:v0'];
  const names = new Set([...keep, 'xjtu-toolbox-shell-v0', 'xjtu-toolbox-shell:/app/:v0']);
  await register('/', names).activate();
  assert.deepEqual([...names], [...keep, 'xjtu-toolbox-shell:/app/:v0']);
  await register('/app/', names).activate();
  assert.deepEqual([...names], keep);
});

test('legacy root cache names remain compatible without an explicit registration scope', async () => {
  const names = new Set(['xjtu-toolbox-shell-v0', 'xjtu-toolbox-shell-v1', 'other-app-offline']);
  await register(null, names).activate();
  assert.deepEqual([...names], ['xjtu-toolbox-shell-v1', 'other-app-offline']);
});

test('offline navigation only searches the current shell and excludes API traffic', async () => {
  const app = register('/app/', new Set());
  assert.equal(app.navigate('/app/api/accounts'), undefined);
  assert.equal(app.navigate('/another/'), undefined);
  assert.equal(await app.navigate('/app/schedule'), 'xjtu-toolbox-shell:/app/:v1');
  assert.deepEqual(app.opened, ['xjtu-toolbox-shell:/app/:v1']);
});
