// 動作パラメータ（秘密情報ではないので git 管理）
#pragma once
#include <stdint.h>

static constexpr uint32_t POLL_INTERVAL_MS = 10000;        // 通常のポーリング間隔
static constexpr uint32_t POLL_BACKOFF_MAX_MS = 60000;     // API 失敗時のバックオフ上限
static constexpr uint32_t HTTP_TIMEOUT_MS = 10000;         // API 呼び出しのタイムアウト
static constexpr uint32_t TCP_CHECK_TIMEOUT_MS = 1500;     // ポート疎通確認のタイムアウト
static constexpr int WOL_REPEAT = 3;                       // 1 回の wake で送るパケット回数（×2 宛先）

static constexpr uint32_t WIFI_RECONNECT_MS = 30000;       // 切断がこれ以上続いたら接続し直す
static constexpr uint32_t WIFI_REBOOT_MS = 5 * 60000;      // 切断がこれ以上続いたら再起動
static constexpr uint32_t API_FAIL_REBOOT_MS = 30 * 60000; // API 失敗がこれ以上続いたら再起動
static constexpr uint32_t WDT_TIMEOUT_S = 60;              // タスクウォッチドッグ

static constexpr int LED_PIN = 2;          // esp32dev のオンボード LED
static constexpr int BOOT_BUTTON_PIN = 0;  // 押すと API を介さず直接 WoL（手動・非常用）
