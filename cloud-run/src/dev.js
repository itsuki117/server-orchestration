// ローカル試験用の起動（Windows / macOS / Linux 共通）。メモリストア + 固定の開発用トークン。
// ESP32 から叩けるよう全インターフェースで待ち受ける。状態は再起動で消える。
process.env.STORE ??= 'memory';
process.env.CLIENT_SECRET ??= 'dev-client';
process.env.SERVER_TOKEN ??= 'dev-server';
process.env.DEVICE_TOKEN ??= 'dev-device';
process.env.LOG_POLLS ??= '1';

const os = await import('node:os');
const port = Number(process.env.PORT) || 8080;
const ips = Object.values(os.networkInterfaces())
  .flat()
  .filter((i) => i && i.family === 'IPv4' && !i.internal)
  .map((i) => i.address);
console.log('[dev] tokens: client=dev-client server=dev-server device=dev-device');
for (const ip of ips) console.log(`[dev] ESP32 の API_BASE_URL 候補: "http://${ip}:${port}"`);

await import('./index.js');
