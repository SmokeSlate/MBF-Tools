import assert from 'node:assert/strict';
import { randomBytes } from 'node:crypto';
import test from 'node:test';
import worker, { SupportSession } from '../api/handler.js';

const token = () => randomBytes(32).toString('base64url');
function environment() {
  const values = new Map();
  const objects = new Map();
  return { SUPPORT_SESSIONS: {
    idFromName(name) { return name; },
    get(id) {
      if (!objects.has(id)) {
        const state = new Map();
        values.set(id, state);
        const storage = {
          async get(key) { return state.get(key); },
          async put(key, value) { state.set(key, value); },
          async delete(key) { state.delete(key); },
          async deleteAll() { state.clear(); },
          async setAlarm() {},
        };
        objects.set(id, new SupportSession({ storage }));
      }
      return objects.get(id);
    },
  }, values };
}
const call = (env, path, body, owner) => worker.fetch(new Request(`https://logs.mbf.tools/support/${path}`, {
  method: body === undefined ? 'GET' : 'POST',
  headers: { ...(owner ? { Authorization: `Bearer ${owner}` } : {}), 'Content-Type': 'application/json' },
  ...(body === undefined ? {} : { body: JSON.stringify(body) }),
}), env);

test('support link requires live host and separate control authorization', async () => {
  const env = environment(), owner = token(), guest = token();
  assert.equal((await call(env, 'api/create', { owner, guest })).status, 200);
  assert.equal((await call(env, `${guest}/state`)).status, 200);
  assert.equal((await call(env, `${guest}/command`, { action: 'openGuide' })).status, 403);
  assert.equal((await call(env, `${guest}/host`, { control: true }, token())).status, 403);
  assert.equal((await call(env, `${guest}/host`, { control: true }, owner)).status, 200);
  assert.equal((await call(env, `${guest}/command`, { action: 'shell' })).status, 400);
  assert.equal((await call(env, `${guest}/command`, { action: 'openGuide' })).status, 200);
  const received = await (await call(env, `${guest}/host`, { control: true }, owner)).json();
  assert.equal(received.command.action, 'openGuide');
  const replay = await (await call(env, `${guest}/host`, { control: true }, owner)).json();
  assert.equal(replay.command, null);
  assert.equal((await call(env, `${guest}/revoke`, {}, owner)).status, 200);
  assert.equal((await call(env, `${guest}/state`)).status, 410);
  assert.equal((await call(env, `${guest}/command`, { action: 'openGuide' })).status, 410);
});

test('support input validation rejects malformed frames and markup', async () => {
  const env = environment(), owner = token(), guest = token();
  await call(env, 'api/create', { owner, guest });
  assert.equal((await call(env, `${guest}/frame`, { image: 'data:text/html;base64,AAAA' }, owner)).status, 400);
  assert.equal((await call(env, `${guest}/message`, { type: 'mark', text: 'here', x: 2, y: 0 })).status, 400);
  assert.equal((await call(env, `${guest}/message`, { type: 'chat', text: 'hello' })).status, 200);
  assert.equal((await call(env, `${guest}/message`, { type: 'chat', text: 'host reply', from: 'support' }, owner)).status, 200);
  const state = await (await call(env, `${guest}/state`)).json();
  assert.equal(state.messages[0].text, 'hello');
  assert.equal(state.messages[0].from, 'support');
  assert.equal(state.messages[1].from, 'host');
});

test('support page script parses and stale host fails closed', async () => {
  const env = environment(), owner = token(), guest = token();
  await call(env, 'api/create', { owner, guest });
  const page = await (await call(env, guest)).text();
  const script = page.match(/<script>([\s\S]*?)<\/script>/)?.[1];
  assert.ok(script);
  assert.match(page, /id="home"/);
  assert.doesNotThrow(() => new Function(script));
  const state = [...env.values.values()][0];
  const session = state.get('session');
  session.lastSeen = Date.now() - 31000;
  state.set('session', session);
  assert.equal((await call(env, `${guest}/state`)).status, 410);
  assert.equal((await call(env, `${guest}/command`, { action: 'openGuide' })).status, 410);
});

test('concurrent commands consume once and revocation blocks later reads', async () => {
  const env = environment(), owner = token(), guest = token();
  await call(env, 'api/create', { owner, guest });
  await call(env, `${guest}/host`, { control: true }, owner);
  const responses = await Promise.all(Array.from({ length: 8 }, () => call(env, `${guest}/command`, { action: 'openHome' })));
  assert.equal(responses.filter(r => r.status === 200).length, 1);
  assert.equal(responses.filter(r => r.status === 409).length, 7);
  const host = await (await call(env, `${guest}/host`, { control: true }, owner)).json();
  assert.equal(host.command.action, 'openHome');
  assert.equal((await call(env, `${guest}/revoke`, {}, owner)).status, 200);
  assert.equal((await call(env, `${guest}/state`)).status, 410);
});

test('support fails closed if the Durable Object binding is absent', async () => {
  const owner = token(), guest = token();
  assert.equal((await call({}, 'api/create', { owner, guest })).status, 503);
  assert.equal((await call({}, `${guest}/state`)).status, 503);
});
