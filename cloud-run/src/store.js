// 状態ドキュメントの永続化。本番は Firestore、テスト・ローカルはメモリ。
// update(fn): 現在の doc を fn に渡し、fn が返した { doc, persist } を保存する（トランザクション）。

import { initialDoc } from './state.js';

export class MemoryStore {
  constructor(doc = initialDoc()) {
    this.doc = structuredClone(doc);
    this.writes = 0;
  }

  async get() {
    return structuredClone(this.doc);
  }

  async update(fn) {
    const result = fn(structuredClone(this.doc));
    if (result.persist !== false) {
      this.doc = structuredClone(result.doc);
      this.writes++;
    }
    return result;
  }
}

export class FirestoreStore {
  constructor({ docPath = 'servers/home', firestore } = {}) {
    this.firestorePromise = firestore
      ? Promise.resolve(firestore)
      : import('@google-cloud/firestore').then(({ Firestore }) => new Firestore());
    this.docPath = docPath;
  }

  async ref() {
    return (await this.firestorePromise).doc(this.docPath);
  }

  async get() {
    const snap = await (await this.ref()).get();
    return snap.exists ? { ...initialDoc(), ...snap.data() } : initialDoc();
  }

  async update(fn) {
    const firestore = await this.firestorePromise;
    const ref = await this.ref();
    return firestore.runTransaction(async (tx) => {
      const snap = await tx.get(ref);
      const current = snap.exists ? { ...initialDoc(), ...snap.data() } : initialDoc();
      const result = fn(current);
      if (result.persist !== false) {
        tx.set(ref, { ...result.doc, updatedAt: Date.now() });
      }
      return result;
    });
  }
}
