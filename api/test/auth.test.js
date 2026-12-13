import assert from 'node:assert/strict';
import { createHash, randomBytes } from 'node:crypto';
import test from 'node:test';
import worker from '../api/handler.js';

function testEnvironment(password) {
  return {
    ADMIN_PASSWORD_HASH: createHash('sha256').update(password).digest('hex'),
    ADMIN_SESSION_SECRET: randomBytes(32).toString('hex'),
    LOGS: {
      async list() {
        return { keys: [], list_complete: true };
      },
      async delete() {},
    },
  };
}

function loginRequest(password) {
  return new Request('https://logs.mbf.tools/admin/login', {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams({ password }),
  });
}

test('admin login issues a signed session without exposing the password hash', async () => {
  const password = 'release-test-password';
  const env = testEnvironment(password);
  const loginResponse = await worker.fetch(loginRequest(password), env);

  assert.equal(loginResponse.status, 302);
  const setCookie = loginResponse.headers.get('set-cookie') || '';
  assert.match(setCookie, /^mbf_admin=/);
  assert.ok(!setCookie.includes(env.ADMIN_PASSWORD_HASH));

  const sessionCookie = setCookie.split(';', 1)[0];
  const adminResponse = await worker.fetch(
    new Request('https://logs.mbf.tools/admin', { headers: { Cookie: sessionCookie } }),
    env,
  );
  assert.equal(adminResponse.status, 200);
  assert.match(await adminResponse.text(), /MBF Tools Admin/);
});

test('admin rejects tampered sessions', async () => {
  const password = 'release-test-password';
  const env = testEnvironment(password);
  const loginResponse = await worker.fetch(loginRequest(password), env);
  const sessionCookie = (loginResponse.headers.get('set-cookie') || '').split(';', 1)[0];
  const signatureStart = sessionCookie.lastIndexOf('.') + 1;
  const alternate = sessionCookie[signatureStart] === 'A' ? 'B' : 'A';
  const tamperedCookie = sessionCookie.slice(0, signatureStart) + alternate
    + sessionCookie.slice(signatureStart + 1);

  const response = await worker.fetch(
    new Request('https://logs.mbf.tools/admin', { headers: { Cookie: tamperedCookie } }),
    env,
  );
  assert.doesNotMatch(await response.text(), /Shared debug logs/);
});

test('admin login fails closed when secrets are missing', async () => {
  const response = await worker.fetch(loginRequest('anything'), {
    LOGS: testEnvironment('anything').LOGS,
  });
  assert.equal(response.status, 503);
});

test('staff plans require a same-origin admin, expire and cannot contain shell commands', async () => {
  const env = testEnvironment('password');
  const login = await worker.fetch(loginRequest('password'), env);
  const cookie = login.headers.get('set-cookie').split(';')[0];
  const data = new Map();
  env.LOGS.put = async (key, value, opts) => { assert.equal(opts.expirationTtl, 1800); data.set(key, JSON.parse(value)); };
  env.LOGS.get = async key => data.get(key);
  const create = (steps, session = cookie, origin = 'https://logs.mbf.tools') => worker.fetch(new Request(
    'https://logs.mbf.tools/admin/plan', {method:'POST', headers:{cookie:session, origin,'content-type':'application/json'},body:JSON.stringify({steps})}),env);
  const steps = [{action:'log'},{action:'mod-disable',id:'chroma'},{action:'launch'}];
  assert.equal((await create(steps, '')).status, 403);
  assert.equal((await create(steps, cookie, 'https://example.org')).status, 403);
  for (const invalid of [[], Array(9).fill(steps[0]), [{action:'shell'}], [{action:'songs'}], [{action:'recent'}], [{action:'log',command:'run'}],
    [{action:'mod-add',id:'bad/id'}], [{action:'mod-remove'}], [{action:'__proto__'}]]) {
    assert.equal((await create(invalid)).status, 400);
  }
  const {url} = await (await create(steps)).json();
  const read = () => worker.fetch(new Request(url, {headers:{accept:'application/json'}}),env);
  assert.deepEqual((await (await read()).json()).steps,steps);
  assert.match(await (await worker.fetch(new Request(url),env)).text(),/mbftools:\/\/plan\//);
  data.values().next().value.expiresAt = 0;
  assert.equal((await read()).status,404);
});
