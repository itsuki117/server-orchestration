import test from 'node:test';
import assert from 'node:assert/strict';
import {
  TIMING,
  devicePoll,
  initialDoc,
  publicView,
  requestStart,
  serverReport,
  shouldPersist,
} from '../src/state.js';

const T0 = 1_700_000_000_000;
const down = { hostUp: false, mcUp: false };
const hostOnly = { hostUp: true, mcUp: false };
const up = { hostUp: true, mcUp: true };

test('happy path: stopped -> requested -> waking -> starting -> running', () => {
  let { doc, accepted } = requestStart(initialDoc(), { player: 'Steve' }, T0);
  assert.equal(accepted, true);
  assert.equal(doc.state, 'requested');
  assert.equal(doc.requestedBy, 'Steve');

  let r = devicePoll(doc, down, T0 + 5_000);
  assert.equal(r.command, 'wake');
  assert.equal(r.doc.state, 'waking');

  r = devicePoll(r.doc, down, T0 + 10_000);
  assert.equal(r.command, 'none', 'no resend before WOL_RESEND_MS');

  r = devicePoll(r.doc, down, T0 + 5_000 + TIMING.WOL_RESEND_MS);
  assert.equal(r.command, 'wake', 'resend after WOL_RESEND_MS');

  r = devicePoll(r.doc, hostOnly, T0 + 60_000);
  assert.equal(r.doc.state, 'starting');

  ({ doc } = serverReport(r.doc, { state: 'running', players: [], maxPlayers: 8 }, T0 + 200_000));
  assert.equal(doc.state, 'running');
  assert.equal(doc.maxPlayers, 8);
});

test('start is rejected unless stopped', () => {
  const { doc } = requestStart(initialDoc(), {}, T0);
  const r = requestStart(doc, {}, T0 + 1000);
  assert.equal(r.accepted, false);
  assert.equal(r.reason, 'already_requested');
});

test('requested times out when device never polls', () => {
  const { doc } = requestStart(initialDoc(), {}, T0);
  const v = publicView(doc, T0 + TIMING.REQUEST_TIMEOUT_MS + 1);
  assert.equal(v.state, 'stopped');
  assert.equal(v.lastError, 'device_unreachable');
  // timed-out request can be retried
  assert.equal(requestStart(doc, {}, T0 + TIMING.REQUEST_TIMEOUT_MS + 1).accepted, true);
});

test('slow boot (~5 min) stays waking and is not timed out', () => {
  assert.ok(TIMING.WAKE_TIMEOUT_MS >= 10 * 60_000, 'real hardware needs ~5 min to boot');
  let { doc } = requestStart(initialDoc(), {}, T0);
  ({ doc } = devicePoll(doc, down, T0 + 1000));
  ({ doc } = devicePoll(doc, down, T0 + 1000 + 6 * 60_000));
  assert.equal(doc.state, 'waking');
  ({ doc } = devicePoll(doc, hostOnly, T0 + 1000 + 6 * 60_000 + 10_000));
  assert.equal(doc.state, 'starting');
});

test('waking times out when host never comes up', () => {
  let { doc } = requestStart(initialDoc(), {}, T0);
  ({ doc } = devicePoll(doc, down, T0 + 1000));
  const r = devicePoll(doc, down, T0 + 1000 + TIMING.WAKE_TIMEOUT_MS + 1);
  assert.equal(r.doc.state, 'stopped');
  assert.equal(r.doc.lastError, 'wake_timeout');
  assert.equal(r.command, 'none');
});

test('starting -> running when port 25565 opens even without server MOD report', () => {
  let { doc } = requestStart(initialDoc(), {}, T0);
  ({ doc } = devicePoll(doc, down, T0 + 1000));
  ({ doc } = devicePoll(doc, hostOnly, T0 + 30_000));
  assert.equal(doc.state, 'starting');
  ({ doc } = devicePoll(doc, up, T0 + 120_000));
  assert.equal(doc.state, 'running');
});

test('running -> stopped after host is down longer than grace', () => {
  let { doc } = serverReport(initialDoc(), { state: 'running', players: ['Alex'] }, T0);
  ({ doc } = devicePoll(doc, down, T0 + 1000));
  assert.equal(doc.state, 'running', 'still within grace');
  ({ doc } = devicePoll(doc, up, T0 + 2000));
  assert.equal(doc.hostDownSince, null, 'grace reset when host is back');
  ({ doc } = devicePoll(doc, down, T0 + 3000));
  ({ doc } = devicePoll(doc, down, T0 + 3000 + TIMING.HOST_DOWN_GRACE_MS + 1));
  assert.equal(doc.state, 'stopped');
  assert.deepEqual(doc.players, []);
});

test('server stopping/stopped reports', () => {
  let { doc } = serverReport(initialDoc(), { state: 'running' }, T0);
  ({ doc } = serverReport(doc, { state: 'stopping' }, T0 + 1));
  assert.equal(doc.state, 'stopping');
  ({ doc } = serverReport(doc, { state: 'stopped' }, T0 + 2));
  assert.equal(doc.state, 'stopped');
});

test('manually started server is picked up from stopped', () => {
  const { doc } = devicePoll(initialDoc(), up, T0);
  assert.equal(doc.state, 'running');
});

test('starting report does not downgrade running', () => {
  let { doc } = serverReport(initialDoc(), { state: 'running' }, T0);
  ({ doc } = serverReport(doc, { state: 'starting' }, T0 + 1));
  assert.equal(doc.state, 'running');
});

test('deviceOnline reflects last poll age', () => {
  const { doc } = devicePoll(initialDoc(), down, T0);
  assert.equal(publicView(doc, T0 + 1000).deviceOnline, true);
  assert.equal(publicView(doc, T0 + TIMING.DEVICE_OFFLINE_MS + 1).deviceOnline, false);
});

test('shouldPersist only writes on change or heartbeat interval', () => {
  const a = devicePoll(initialDoc(), down, T0).doc;
  const b = devicePoll(a, down, T0 + 10_000).doc;
  assert.equal(shouldPersist(a, b, T0 + 10_000), false);
  const c = devicePoll(a, down, T0 + TIMING.HEARTBEAT_PERSIST_MS).doc;
  assert.equal(shouldPersist(a, c, T0 + TIMING.HEARTBEAT_PERSIST_MS), true);
  const d = devicePoll(a, hostOnly, T0 + 10_000).doc;
  assert.equal(shouldPersist(a, d, T0 + 10_000), true, 'hostUp change is persisted');
});

test('input doc is not mutated', () => {
  const doc = initialDoc();
  const snapshot = structuredClone(doc);
  requestStart(doc, {}, T0);
  devicePoll(doc, up, T0);
  serverReport(doc, { state: 'running', players: ['x'] }, T0);
  assert.deepEqual(doc, snapshot);
});
