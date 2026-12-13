// このファイルを secrets.h にコピーして値を埋めてください（secrets.h は git 管理外）
#pragma once

// ---- Wi-Fi（2.4GHz のみ）----
#define WIFI_SSID     "your-ssid"
#define WIFI_PASSWORD "your-password"

// ---- Cloud Run API ----
// 本番:       "https://home-server-api-xxxxx.a.run.app"（証明書は root_ca.h で検証）
// ローカル試験: PC で `npm run dev` した API を指す。例 "http://192.168.11.20:8080"
#define API_BASE_URL  "http://192.168.11.20:8080"
// 本番: Secret Manager の DEVICE_TOKEN の値 / ローカル試験: "dev-device"
#define DEVICE_TOKEN  "dev-device"

// ---- 起動対象サーバー ----
#define TARGET_MAC    "AA:BB:CC:DD:EE:FF"   // `ip link show enp2s0` の link/ether
#define TARGET_IP     "192.168.11.5"
#define BROADCAST_IP  "192.168.11.255"
#define WOL_PORT      9

// ---- 疎通確認ポート ----
#define HOST_CHECK_PORT 22      // OS 起動判定（SSH）
#define MC_CHECK_PORT   25565   // Minecraft 起動判定
