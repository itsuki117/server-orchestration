// 状態遷移ロジック（純粋関数）。Firestore や HTTP に依存しないのでテスト可能。
//
// 状態:
//   stopped   : 停止中
//   requested : MOD から起動リクエストを受け付けた。ESP32 の次回ポーリング待ち
//   waking    : ESP32 が WoL を送信した。ホスト（OS）の起動待ち
//   starting  : ホストは起動済み。Minecraft サーバーのロード待ち
//   running   : Minecraft サーバー稼働中
//   stopping  : サーバー MOD が停止処理を開始した（無人自動停止など）
//
// 各関数は (doc, input, now:number[ms]) を受け取り { doc, ...response } を返す。doc は破壊しない。

export const STATES = ['stopped', 'requested', 'waking', 'starting', 'running', 'stopping'];

export const TIMING = {
  REQUEST_TIMEOUT_MS: 2 * 60_000, // requested のまま ESP32 が来ない → device_unreachable
  WAKE_TIMEOUT_MS: 10 * 60_000, // WoL 送信後ホストが起動しない（実機は電源投入から SSH 可能まで約 5 分。余裕を見て 10 分）
  WOL_RESEND_MS: 30_000, // waking 中の WoL 再送間隔
  START_TIMEOUT_MS: 15 * 60_000, // ホスト起動後 MC が起動しない（重い modpack なので長め）
  HOST_DOWN_GRACE_MS: 90_000, // ホスト DOWN がこの時間続いたら stopped とみなす
  DEVICE_OFFLINE_MS: 60_000, // ESP32 の最終ポーリングがこれより古ければオフライン扱い
  HEARTBEAT_PERSIST_MS: 60_000, // 変化がなくてもこの間隔でハートビートを保存
};

export function initialDoc() {
  return {
    state: 'stopped',
    stateChangedAt: 0,
    requestedAt: null,
    requestedBy: null,
    lastWolAt: null,
    hostDownSince: null,
    lastError: null,
    players: [],
    maxPlayers: null,
    device: { lastSeenAt: null, hostUp: null, mcUp: null },
    server: { lastReportAt: null },
  };
}

function clone(doc) {
  return structuredClone({ ...initialDoc(), ...doc });
}

function setState(doc, state, now, extra = {}) {
  if (doc.state !== state) {
    doc.state = state;
    doc.stateChangedAt = now;
  }
  if (state === 'stopped') {
    doc.players = [];
    doc.hostDownSince = null;
    doc.lastWolAt = null;
  }
  Object.assign(doc, extra);
}

// 時間経過による遷移。読み取り時にも適用する（遅延評価）。
export function applyTimeouts(input, now) {
  const doc = clone(input);
  const age = now - (doc.stateChangedAt ?? 0);
  if (doc.state === 'requested' && age > TIMING.REQUEST_TIMEOUT_MS) {
    setState(doc, 'stopped', now, { lastError: 'device_unreachable' });
  } else if (doc.state === 'waking' && age > TIMING.WAKE_TIMEOUT_MS) {
    setState(doc, 'stopped', now, { lastError: 'wake_timeout' });
  } else if (doc.state === 'starting' && age > TIMING.START_TIMEOUT_MS) {
    setState(doc, 'stopped', now, { lastError: 'start_timeout' });
  }
  return doc;
}

// MOD（クライアント）からの起動リクエスト
export function requestStart(input, { player }, now) {
  const doc = applyTimeouts(input, now);
  if (doc.state !== 'stopped') {
    return { doc, accepted: false, reason: `already_${doc.state}` };
  }
  setState(doc, 'requested', now, {
    requestedAt: now,
    requestedBy: player ?? null,
    lastError: null,
  });
  return { doc, accepted: true };
}

// ESP32 のポーリング。hostUp: OS が起動しているか / mcUp: 25565 が開いているか
export function devicePoll(input, { hostUp, mcUp }, now) {
  const doc = applyTimeouts(input, now);
  doc.device = { lastSeenAt: now, hostUp, mcUp };
  let command = 'none';

  if (hostUp) {
    doc.hostDownSince = null;
  } else if (['starting', 'running', 'stopping'].includes(doc.state)) {
    doc.hostDownSince ??= now;
    if (now - doc.hostDownSince > TIMING.HOST_DOWN_GRACE_MS) {
      setState(doc, 'stopped', now);
    }
  }

  switch (doc.state) {
    case 'requested':
      setState(doc, 'waking', now, { lastWolAt: now });
      command = 'wake';
      break;
    case 'waking':
      if (hostUp) {
        setState(doc, mcUp ? 'running' : 'starting', now);
      } else if (now - (doc.lastWolAt ?? 0) >= TIMING.WOL_RESEND_MS) {
        doc.lastWolAt = now;
        command = 'wake';
      }
      break;
    case 'starting':
      // サーバー MOD の報告が来なくても、25565 が開いたら稼働とみなす
      if (mcUp) setState(doc, 'running', now);
      break;
    case 'stopped':
      // 手動起動されたサーバーにも追従する
      if (hostUp && mcUp) setState(doc, 'running', now, { lastError: null });
      break;
    default:
      break;
  }
  return { doc, command };
}

// サーバー側 MOD からの状態報告
export function serverReport(input, { state, players, maxPlayers }, now) {
  const doc = applyTimeouts(input, now);
  doc.server = { lastReportAt: now };
  if (Array.isArray(players)) doc.players = players;
  if (Number.isInteger(maxPlayers)) doc.maxPlayers = maxPlayers;

  switch (state) {
    case 'starting':
      if (doc.state !== 'running') setState(doc, 'starting', now);
      break;
    case 'running':
      setState(doc, 'running', now, { lastError: null });
      break;
    case 'stopping':
      setState(doc, 'stopping', now);
      break;
    case 'stopped':
      setState(doc, 'stopped', now);
      break;
    default:
      throw new Error(`invalid state: ${state}`);
  }
  return { doc };
}

// クライアントに返す公開ビュー
export function publicView(input, now) {
  const doc = applyTimeouts(input, now);
  const lastSeen = doc.device?.lastSeenAt;
  return {
    state: doc.state,
    stateChangedAt: iso(doc.stateChangedAt),
    requestedBy: doc.requestedBy,
    players: doc.players,
    playerCount: doc.players.length,
    maxPlayers: doc.maxPlayers,
    lastError: doc.lastError,
    deviceOnline: lastSeen != null && now - lastSeen <= TIMING.DEVICE_OFFLINE_MS,
  };
}

// Firestore の書き込み回数を抑えるため、ハートビート以外の変化がなければ一定間隔でのみ保存する。
// （ESP32 が 10 秒間隔でポーリングしても書き込みは 1 日 ~1,500 回程度に収まる）
export function shouldPersist(before, after, now) {
  const strip = (d) => {
    const { device, ...rest } = d ?? {};
    return JSON.stringify({ ...rest, hostUp: device?.hostUp, mcUp: device?.mcUp });
  };
  if (strip(before) !== strip(after)) return true;
  const prevSeen = before?.device?.lastSeenAt ?? 0;
  return now - prevSeen >= TIMING.HEARTBEAT_PERSIST_MS;
}

function iso(ms) {
  return ms ? new Date(ms).toISOString() : null;
}
