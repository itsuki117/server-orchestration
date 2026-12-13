import crypto from 'node:crypto';
import express from 'express';
import { devicePoll, publicView, requestStart, serverReport, shouldPersist } from './state.js';

// 認証トークンは 3 種類に分ける:
//   CLIENT_SECRET : 全プレイヤーのクライアント MOD に配る共有の合言葉（起動リクエスト・状態取得のみ）
//   SERVER_TOKEN  : 自宅サーバーの MOD だけが持つ（状態報告）。クライアントに配る合言葉で
//                   「running」などを偽装されないよう分離する
//   DEVICE_TOKEN  : ESP32 だけが持つ（ポーリング）
function bearerOrKey(req) {
  const auth = req.get('authorization') ?? '';
  if (auth.startsWith('Bearer ')) return auth.slice(7);
  return req.get('x-api-key') ?? '';
}

function safeEqual(a, b) {
  const ha = crypto.createHash('sha256').update(String(a)).digest();
  const hb = crypto.createHash('sha256').update(String(b)).digest();
  return crypto.timingSafeEqual(ha, hb) && String(a).length > 0;
}

function requireToken(expected) {
  return (req, res, next) => {
    if (!safeEqual(bearerOrKey(req), expected)) {
      return res.status(401).json({ error: 'unauthorized' });
    }
    next();
  };
}

const PLAYER_RE = /^[A-Za-z0-9_]{1,16}$/; // Minecraft のプレイヤー名

function parseUpDown(v) {
  if (v === 'up') return true;
  if (v === 'down') return false;
  return null;
}

export function createApp({ store, secrets, now = () => Date.now(), logger = console, logPolls = false }) {
  for (const k of ['client', 'server', 'device']) {
    if (!secrets?.[k]) throw new Error(`missing secret: ${k}`);
  }
  const app = express();
  app.disable('x-powered-by');
  app.use(express.json({ limit: '8kb' }));

  const wrap = (fn) => (req, res, next) => fn(req, res).catch(next);

  app.get('/healthz', (_req, res) => res.json({ ok: true }));

  // ---- クライアント MOD ----
  app.get(
    '/v1/status',
    requireToken(secrets.client),
    wrap(async (_req, res) => {
      res.json(publicView(await store.get(), now()));
    }),
  );

  app.post(
    '/v1/start',
    requireToken(secrets.client),
    wrap(async (req, res) => {
      const player = req.body?.player;
      if (player != null && !PLAYER_RE.test(player)) {
        return res.status(400).json({ error: 'invalid player' });
      }
      const t = now();
      const result = await store.update((doc) => {
        const r = requestStart(doc, { player }, t);
        return { ...r, persist: r.accepted };
      });
      if (result.accepted) logger.info?.(`start requested by ${player ?? '(unknown)'}`);
      res
        .status(result.accepted ? 202 : 409)
        .json({ accepted: result.accepted, reason: result.reason ?? null, ...publicView(result.doc, t) });
    }),
  );

  // ---- ESP32 ----
  // GET /v1/device/poll?host=up|down&mc=up|down
  app.get(
    '/v1/device/poll',
    requireToken(secrets.device),
    wrap(async (req, res) => {
      const hostUp = parseUpDown(req.query.host);
      const mcUp = parseUpDown(req.query.mc);
      if (hostUp === null || mcUp === null) {
        return res.status(400).json({ error: 'host and mc query params required (up|down)' });
      }
      const t = now();
      const result = await store.update((doc) => {
        const r = devicePoll(doc, { hostUp, mcUp }, t);
        return { ...r, persist: shouldPersist(doc, r.doc, t) };
      });
      if (logPolls) {
        logger.info?.(`device poll host=${req.query.host} mc=${req.query.mc} -> command=${result.command} state=${result.doc.state}`);
      } else if (result.command !== 'none') {
        logger.info?.(`device command: ${result.command}`);
      }
      res.json({ command: result.command, state: result.doc.state });
    }),
  );

  // ---- サーバー MOD ----
  // POST /v1/server/report { state: starting|running|stopping|stopped, players?: string[], maxPlayers?: int }
  app.post(
    '/v1/server/report',
    requireToken(secrets.server),
    wrap(async (req, res) => {
      const { state, players, maxPlayers } = req.body ?? {};
      if (!['starting', 'running', 'stopping', 'stopped'].includes(state)) {
        return res.status(400).json({ error: 'invalid state' });
      }
      if (players != null && (!Array.isArray(players) || players.length > 200 || !players.every((p) => PLAYER_RE.test(p)))) {
        return res.status(400).json({ error: 'invalid players' });
      }
      if (maxPlayers != null && !(Number.isInteger(maxPlayers) && maxPlayers >= 0 && maxPlayers <= 1000)) {
        return res.status(400).json({ error: 'invalid maxPlayers' });
      }
      const t = now();
      const result = await store.update((doc) => serverReport(doc, { state, players, maxPlayers }, t));
      res.json({ state: result.doc.state });
    }),
  );

  app.use((_req, res) => res.status(404).json({ error: 'not found' }));
  // eslint-disable-next-line no-unused-vars
  app.use((err, _req, res, _next) => {
    if (err.type === 'entity.parse.failed') return res.status(400).json({ error: 'invalid json' });
    logger.error?.(err);
    res.status(500).json({ error: 'internal' });
  });
  return app;
}
