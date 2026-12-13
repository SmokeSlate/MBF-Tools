import assert from 'node:assert/strict';
import test from 'node:test';
import worker from '../api/handler.js';

test('invalid diagnostic and follow-up JSON has no storage side effects', async () => {
  const env = {
    OPENROUTER_API_KEY: 'test-configured',
    LOGS: {
      get() { assert.fail('Invalid requests must not read KV'); },
      put() { assert.fail('Invalid requests must not write KV'); },
    },
  };

  for (const [path, body] of [
    ['/', '[]'],
    ['/', 'null'],
    ['/followup/abc12', '[]'],
    ['/followup/abc12', 'null'],
    ['/followup/abc12', '{"question":{"text":"hello"}}'],
  ]) {
    const response = await worker.fetch(new Request(`https://logs.mbf.tools${path}`, {
      method: 'POST',
      body,
    }), env);
    assert.equal(response.status, 400, `${path}: ${body}`);
    assert.equal((await response.json()).ok, false);
  }
});
