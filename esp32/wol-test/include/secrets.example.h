// このファイルを secrets.h にコピーして値を埋めてください（secrets.h は git 管理外）
#pragma once

// Wi-Fi（ESP32 は 2.4GHz のみ対応）
#define WIFI_SSID     "your-ssid"
#define WIFI_PASSWORD "your-password"

// 起動対象サーバー（Ubuntu, enp2s0）
// MAC は サーバー上で `ip link show enp2s0` の link/ether の値
#define TARGET_MAC        "AA:BB:CC:DD:EE:FF"
#define TARGET_IP         "192.168.11.5"
#define BROADCAST_IP      "192.168.11.255"   // サブネット /24 前提
#define WOL_PORT          9                  // 9 または 7

// 起動確認用: このポートに TCP 接続できたら「起動済み」と判定（SSH）
#define HEALTHCHECK_PORT  22
