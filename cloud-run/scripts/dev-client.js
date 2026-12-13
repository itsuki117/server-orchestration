// ローカル API を叩く試験用クライアント（クライアント MOD / サーバー MOD の代わり）
//   node scripts/dev-client.js status
//   node scripts/dev-client.js start [player]
//   node scripts/dev-client.js report <starting|running|stopping|stopped> [player...]
// 環境変数: API (既定 http://localhost:8080), CLIENT_SECRET, SERVER_TOKEN
const api = (process.env.API || 'http://localhost:8080').replace(/\/+$/, '');
const client = process.env.CLIENT_SECRET || 'dev-client';
const server = process.env.SERVER_TOKEN || 'dev-server';
const [cmd, ...args] = process.argv.slice(2);

async function call(method, path, token, body) {
  const res = await fetch(api + path, {
    method,
    headers: { authorization: `Bearer ${token}`, ...(body ? { 'content-type': 'application/json' } : {}) },
    body: body ? JSON.stringify(body) : undefined,
  });
  console.log(res.status, JSON.stringify(await res.json(), null, 2));
}

switch (cmd) {
  case 'status':
    await call('GET', '/v1/status', client);
    break;
  case 'start':
    await call('POST', '/v1/start', client, { player: args[0] || 'TestPlayer' });
    break;
  case 'report':
    await call('POST', '/v1/server/report', server, { state: args[0], players: args.slice(1) });
    break;
  default:
    console.log('usage: node scripts/dev-client.js status | start [player] | report <state> [player...]');
    process.exitCode = 1;
}
