import test from 'node:test';
import assert from 'node:assert/strict';
import { createApp } from '../src/app.js';
import { MemoryStore } from '../src/store.js';

const secrets = { client: 'c-secret', server: 's-secret', device: 'd-secret' };

async function withServer(fn) {
  let clock = 1_700_000_000_000;
  const store = new MemoryStore();
  const app = createApp({ store, secrets, now: () => clock, logger: {} });
  const server = app.listen(0);
  await new Promise((r) => server.once('listening', r));
  const base = `http://127.0.0.1:${server.address().port}`;
  const call = async (method, path, { token, body } = {}) => {
    const res = await fetch(base + path, {
      method,
      headers: {
        ...(token ? { authorization: `Bearer ${token}` } : {}),
        ...(body ? { 'content-type': 'application/json' } : {}),
      },
      body: body ? JSON.stringify(body) : undefined,
    });
    return { status: res.status, body: await res.json() };
  };
  try {
    await fn({ call, store, base, advance: (ms) => (clock += ms) });
  } finally {
    server.close();
  }
}

test('auth: each endpoint requires its own token', () =>
  withServer(async ({ call }) => {
    assert.equal((await call('GET', '/v1/status')).status, 401);
    assert.equal((await call('GET', '/v1/status', { token: 'd-secret' })).status, 401);
    assert.equal((await call('GET', '/v1/status', { token: 'c-secret' })).status, 200);
    assert.equal((await call('GET', '/v1/device/poll?host=down&mc=down', { token: 'c-secret' })).status, 401);
    assert.equal(
      (await call('POST', '/v1/server/report', { token: 'c-secret', body: { state: 'running' } })).status,
      401,
      'client secret cannot spoof server reports',
    );
  }));

test('x-api-key header is accepted for the client secret', () =>
  withServer(async ({ base }) => {
    const ok = await fetch(`${base}/v1/status`, { headers: { 'x-api-key': 'c-secret' } });
    assert.equal(ok.status, 200);
    const ng = await fetch(`${base}/v1/status`, { headers: { 'x-api-key': 'wrong' } });
    assert.equal(ng.status, 401);
  }));

test('end-to-end flow over HTTP', () =>
  withServer(async ({ call, advance, store }) => {
    let r = await call('POST', '/v1/start', { token: 'c-secret', body: { player: 'Steve' } });
    assert.equal(r.status, 202);
    assert.equal(r.body.state, 'requested');

    r = await call('POST', '/v1/start', { token: 'c-secret', body: { player: 'Alex' } });
    assert.equal(r.status, 409);
    assert.equal(r.body.reason, 'already_requested');

    advance(5000);
    r = await call('GET', '/v1/device/poll?host=down&mc=down', { token: 'd-secret' });
    assert.deepEqual(r.body, { command: 'wake', state: 'waking' });

    advance(5000);
    const writesBefore = store.writes;
    r = await call('GET', '/v1/device/poll?host=down&mc=down', { token: 'd-secret' });
    assert.equal(r.body.command, 'none');
    assert.equal(store.writes, writesBefore, 'unchanged poll is not persisted');

    advance(40_000);
    r = await call('GET', '/v1/device/poll?host=up&mc=down', { token: 'd-secret' });
    assert.equal(r.body.state, 'starting');

    advance(120_000);
    r = await call('POST', '/v1/server/report', {
      token: 's-secret',
      body: { state: 'running', players: ['Steve'], maxPlayers: 10 },
    });
    assert.equal(r.body.state, 'running');

    r = await call('GET', '/v1/status', { token: 'c-secret' });
    assert.equal(r.body.state, 'running');
    assert.equal(r.body.playerCount, 1);
    assert.equal(r.body.deviceOnline, false, 'last device poll was >60s ago');
  }));

test('validation', () =>
  withServer(async ({ call }) => {
    assert.equal((await call('POST', '/v1/start', { token: 'c-secret', body: { player: 'bad name!' } })).status, 400);
    assert.equal((await call('GET', '/v1/device/poll?host=maybe&mc=down', { token: 'd-secret' })).status, 400);
    assert.equal((await call('POST', '/v1/server/report', { token: 's-secret', body: { state: 'nope' } })).status, 400);
    assert.equal(
      (await call('POST', '/v1/server/report', { token: 's-secret', body: { state: 'running', players: 'x' } })).status,
      400,
    );
    assert.equal((await call('GET', '/nope')).status, 404);
  }));

test('createApp refuses to start without secrets', () => {
  assert.throws(() => createApp({ store: new MemoryStore(), secrets: { client: 'x' } }), /missing secret/);
});
