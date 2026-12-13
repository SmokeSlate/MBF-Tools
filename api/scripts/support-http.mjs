// Run against `wrangler dev --local --port 8788` to exercise two HTTP clients.
import assert from 'node:assert/strict';
import { randomBytes } from 'node:crypto';

const token = () => randomBytes(32).toString('base64url');
const owner = token(), guest = token(), base = 'http://127.0.0.1:8788/support';
async function request(path, body, secret) {
  const response = await fetch(`${base}/${path}`, {
    method: body === undefined ? 'GET' : 'POST',
    headers: { 'Content-Type': 'application/json', ...(secret ? { Authorization: `Bearer ${secret}` } : {}) },
    ...(body === undefined ? {} : { body: JSON.stringify(body) }),
  });
  return { status: response.status, data: await response.json() };
}
assert.equal((await request('api/create', { owner, guest })).status, 200);
assert.equal((await request(`${guest}/frame`, { image: 'data:image/jpeg;base64,AAAA' }, owner)).status, 200);
assert.equal((await request(`${guest}/message`, { type: 'chat', text: 'Can you see this?' })).status, 200);
assert.equal((await request(`${guest}/message`, { type: 'mark', text: 'Here', x: 0.5, y: 0.5 })).status, 200);
assert.equal((await request(`${guest}/command`, { action: 'openGuide' })).status, 403);
assert.equal((await request(`${guest}/host`, { control: true }, owner)).status, 200);
assert.equal((await request(`${guest}/command`, { action: 'openGuide' })).status, 200);
const host = await request(`${guest}/host`, { control: true }, owner);
assert.equal(host.data.command.action, 'openGuide');
const state = await request(`${guest}/state`);
assert.equal(state.data.messages.length, 2);
assert.equal(state.data.frame, 'data:image/jpeg;base64,AAAA');
assert.equal((await request(`${guest}/revoke`, {}, owner)).status, 200);
assert.equal((await request(`${guest}/state`)).status, 410);
console.log('Two-party HTTP support flow passed');
