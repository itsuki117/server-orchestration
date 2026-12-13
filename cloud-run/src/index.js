import { createApp } from './app.js';
import { FirestoreStore, MemoryStore } from './store.js';

const env = process.env;
const store =
  env.STORE === 'memory' ? new MemoryStore() : new FirestoreStore({ docPath: env.STATE_DOC || 'servers/home' });

const app = createApp({
  store,
  secrets: { client: env.CLIENT_SECRET, server: env.SERVER_TOKEN, device: env.DEVICE_TOKEN },
  logPolls: env.LOG_POLLS === '1',
});

const port = Number(env.PORT) || 8080;
app.listen(port, () => console.log(`listening on :${port} (store=${env.STORE === 'memory' ? 'memory' : 'firestore'})`));
