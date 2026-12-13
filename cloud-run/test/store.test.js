import test from 'node:test';
import assert from 'node:assert/strict';
import { FirestoreStore } from '../src/store.js';

// Firestore の最小フェイク（doc().get / runTransaction / tx.get / tx.set）
function fakeFirestore() {
  const data = new Map();
  const snap = (path) => ({ exists: data.has(path), data: () => structuredClone(data.get(path)) });
  return {
    data,
    doc: (path) => ({ path, get: async () => snap(path) }),
    runTransaction: async (fn) => {
      const pending = [];
      const result = await fn({
        get: async (ref) => snap(ref.path),
        set: (ref, value) => pending.push([ref.path, structuredClone(value)]),
      });
      for (const [p, v] of pending) data.set(p, v);
      return result;
    },
  };
}

test('FirestoreStore returns initial doc when missing and persists updates', async () => {
  const fs = fakeFirestore();
  const store = new FirestoreStore({ firestore: fs, docPath: 'servers/home' });
  assert.equal((await store.get()).state, 'stopped');

  await store.update((doc) => ({ doc: { ...doc, state: 'requested' } }));
  assert.equal(fs.data.get('servers/home').state, 'requested');
  assert.ok(fs.data.get('servers/home').updatedAt);

  await store.update((doc) => ({ doc: { ...doc, state: 'waking' }, persist: false }));
  assert.equal((await store.get()).state, 'requested', 'persist:false skips write');
});
