// ESP32 本番ファームウェア（自宅 LAN に常時設置）
//
//  10 秒ごとに:
//    1. サーバーの TCP 22（OS）/ 25565（Minecraft）の疎通を確認
//    2. GET {API_BASE_URL}/v1/device/poll?host=up|down&mc=up|down を送る
//    3. 応答が {"command":"wake"} なら WoL マジックパケットをブロードキャスト
//
//  障害時:
//    - API 失敗時は 10s → 20s → 40s → 60s とバックオフ。30 分失敗し続けたら再起動
//    - Wi-Fi 切断が 30 秒続いたら接続し直し、5 分続いたら再起動
//    - タスクウォッチドッグ（60 秒）で固まったら再起動
//
//  LED（GPIO2）: 点灯 = 正常 / ゆっくり点滅 = API エラー / 速い点滅 = Wi-Fi 切断
//  BOOT ボタン: API を介さず直接 WoL を送る（手動・非常用）
//  シリアル（115200）: p=今すぐポーリング w=WoL 送信 s=状態表示 h=ヘルプ

#include <Arduino.h>
#include <HTTPClient.h>
#include <WiFi.h>
#include <WiFiClientSecure.h>
#include <WiFiUdp.h>
#include <esp_arduino_version.h>
#include <esp_task_wdt.h>

#include "config.h"
#include "json_extract.h"
#include "root_ca.h"

#if __has_include("secrets.h")
#include "secrets.h"
#else
#error "include/secrets.h がありません。secrets.example.h をコピーして作成してください"
#endif

// ---------------------------------------------------------------- 状態
static uint8_t targetMac[6];
static IPAddress targetIp, broadcastIp;
static WiFiUDP udp;

static uint32_t nextPollAt = 0;
static uint32_t consecutiveFailures = 0;
static uint32_t lastApiOkAt = 0;
static uint32_t wifiLostAt = 0;
static bool wifiWasConnected = false;
static bool lastHostUp = false, lastMcUp = false;
static char lastState[16] = "?";
static uint32_t wolSentCount = 0;

#define LOG(fmt, ...) Serial.printf("[%7lu] " fmt "\n", (unsigned long)(millis() / 1000), ##__VA_ARGS__)

// ---------------------------------------------------------------- ユーティリティ
static bool parseMac(const char *str, uint8_t out[6]) {
  unsigned int b[6];
  if (sscanf(str, "%x:%x:%x:%x:%x:%x", &b[0], &b[1], &b[2], &b[3], &b[4], &b[5]) != 6 &&
      sscanf(str, "%x-%x-%x-%x-%x-%x", &b[0], &b[1], &b[2], &b[3], &b[4], &b[5]) != 6) {
    return false;
  }
  for (int i = 0; i < 6; i++) {
    if (b[i] > 0xFF) return false;
    out[i] = static_cast<uint8_t>(b[i]);
  }
  return true;
}

static void halt(const char *msg) {
  LOG("[fatal] %s", msg);
  while (true) {
    digitalWrite(LED_PIN, !digitalRead(LED_PIN));
    delay(100);
    esp_task_wdt_reset();
  }
}

static void setupWatchdog() {
#if ESP_ARDUINO_VERSION_MAJOR >= 3
  esp_task_wdt_config_t cfg = {};
  cfg.timeout_ms = WDT_TIMEOUT_S * 1000;
  cfg.idle_core_mask = 0;
  cfg.trigger_panic = true;
  esp_task_wdt_reconfigure(&cfg);
#else
  esp_task_wdt_init(WDT_TIMEOUT_S, true);
#endif
  esp_task_wdt_add(nullptr);
}

// ---------------------------------------------------------------- Wi-Fi
static void startWiFi() {
  WiFi.mode(WIFI_STA);
  WiFi.setSleep(false);  // 省電力モードだとブロードキャストが不安定になることがある
  WiFi.setAutoReconnect(true);
  WiFi.begin(WIFI_SSID, WIFI_PASSWORD);
}

// 毎ループ呼ぶ。接続中なら true
static bool maintainWiFi() {
  const uint32_t now = millis();
  if (WiFi.status() == WL_CONNECTED) {
    if (!wifiWasConnected) {
      LOG("[wifi] connected ip=%s rssi=%ddBm", WiFi.localIP().toString().c_str(), WiFi.RSSI());
      wifiWasConnected = true;
      nextPollAt = now;  // つながったらすぐポーリング
    }
    wifiLostAt = 0;
    return true;
  }
  if (wifiWasConnected) {
    LOG("[wifi] disconnected");
    wifiWasConnected = false;
  }
  if (wifiLostAt == 0) wifiLostAt = now;
  const uint32_t lost = now - wifiLostAt;
  static uint32_t lastRetryAt = 0;
  if (lost >= WIFI_REBOOT_MS) {
    LOG("[wifi] down for %lus, rebooting", (unsigned long)(lost / 1000));
    delay(100);
    ESP.restart();
  }
  if (lost >= WIFI_RECONNECT_MS && now - lastRetryAt >= WIFI_RECONNECT_MS) {
    lastRetryAt = now;
    LOG("[wifi] reconnecting (down %lus)", (unsigned long)(lost / 1000));
    WiFi.disconnect(true);
    delay(200);
    startWiFi();
  }
  return false;
}

// ---------------------------------------------------------------- WoL / 疎通確認
static void sendWol(const char *reason) {
  uint8_t pkt[102];
  memset(pkt, 0xFF, 6);
  for (int i = 0; i < 16; i++) memcpy(pkt + 6 + i * 6, targetMac, 6);
  const IPAddress limited(255, 255, 255, 255);
  int ok = 0;
  for (int n = 0; n < WOL_REPEAT; n++) {
    for (const IPAddress &dst : {broadcastIp, limited}) {
      if (udp.beginPacket(dst, WOL_PORT)) {
        udp.write(pkt, sizeof(pkt));
        if (udp.endPacket() == 1) ok++;
      }
    }
    delay(50);
  }
  wolSentCount++;
  LOG("[wol] sent (%s): %d/%d packets ok", reason, ok, WOL_REPEAT * 2);
}

static bool tcpOpen(uint16_t port) {
  WiFiClient c;
  bool up = c.connect(targetIp, port, TCP_CHECK_TIMEOUT_MS);
  c.stop();
  return up;
}

// ---------------------------------------------------------------- API
static String pollUrl(bool hostUp, bool mcUp) {
  String base = API_BASE_URL;
  while (base.endsWith("/")) base.remove(base.length() - 1);
  return base + "/v1/device/poll?host=" + (hostUp ? "up" : "down") + "&mc=" + (mcUp ? "up" : "down");
}

// 成功なら true。command に "wake"/"none" などを入れる
static bool callPoll(bool hostUp, bool mcUp, char *command, size_t commandSize) {
  const String url = pollUrl(hostUp, mcUp);
  const bool https = url.startsWith("https://");

  WiFiClient plain;
  WiFiClientSecure secure;
  if (https) {
    secure.setCACert(GOOGLE_ROOT_CAS);
    secure.setTimeout(HTTP_TIMEOUT_MS / 1000);
  }
  HTTPClient http;
  http.setConnectTimeout(HTTP_TIMEOUT_MS);
  http.setTimeout(HTTP_TIMEOUT_MS);
  http.setReuse(false);
  if (!http.begin(https ? static_cast<WiFiClient &>(secure) : plain, url)) {
    LOG("[api] invalid url: %s", url.c_str());
    return false;
  }
  http.addHeader("Authorization", String("Bearer ") + DEVICE_TOKEN);
  http.setUserAgent("home-server-esp32/1.0");

  const int code = http.GET();
  if (code <= 0) {
    LOG("[api] request failed: %s", HTTPClient::errorToString(code).c_str());
    http.end();
    return false;
  }
  const String body = http.getString();
  http.end();

  if (code == 401) {
    LOG("[api] 401 unauthorized: DEVICE_TOKEN が API 側と一致していません");
    return false;
  }
  if (code != 200) {
    LOG("[api] HTTP %d: %s", code, body.substring(0, 120).c_str());
    return false;
  }
  if (!jsonExtractString(body.c_str(), "command", command, commandSize)) {
    LOG("[api] unexpected response: %s", body.substring(0, 120).c_str());
    return false;
  }
  char state[16];
  if (jsonExtractString(body.c_str(), "state", state, sizeof(state)) && strcmp(state, lastState) != 0) {
    LOG("[state] %s -> %s", lastState, state);
    strlcpy(lastState, state, sizeof(lastState));
  }
  return true;
}

static void pollOnce() {
  const uint32_t now = millis();
  const bool hostUp = tcpOpen(HOST_CHECK_PORT);
  const bool mcUp = hostUp && tcpOpen(MC_CHECK_PORT);
  if (hostUp != lastHostUp || mcUp != lastMcUp) {
    LOG("[check] host=%s mc=%s", hostUp ? "up" : "down", mcUp ? "up" : "down");
    lastHostUp = hostUp;
    lastMcUp = mcUp;
  }
  esp_task_wdt_reset();

  char command[16] = "";
  if (callPoll(hostUp, mcUp, command, sizeof(command))) {
    if (consecutiveFailures > 0) LOG("[api] recovered after %lu failures", (unsigned long)consecutiveFailures);
    consecutiveFailures = 0;
    lastApiOkAt = millis();
    if (strcmp(command, "wake") == 0) sendWol("api");
    nextPollAt = now + POLL_INTERVAL_MS;
  } else {
    consecutiveFailures++;
    uint32_t backoff = POLL_INTERVAL_MS << (consecutiveFailures < 4 ? consecutiveFailures : 4);
    if (backoff > POLL_BACKOFF_MAX_MS) backoff = POLL_BACKOFF_MAX_MS;
    nextPollAt = millis() + backoff;
    LOG("[api] failure #%lu, retry in %lus", (unsigned long)consecutiveFailures, (unsigned long)(backoff / 1000));
    if (millis() - lastApiOkAt >= API_FAIL_REBOOT_MS) {
      LOG("[api] no success for %lu min, rebooting", (unsigned long)(API_FAIL_REBOOT_MS / 60000));
      delay(100);
      ESP.restart();
    }
  }
}

// ---------------------------------------------------------------- LED / 入力
static void updateLed(bool wifiOk) {
  const uint32_t now = millis();
  bool on;
  if (!wifiOk) on = (now / 150) % 2;                   // 速い点滅
  else if (consecutiveFailures > 0) on = (now / 1000) % 2;  // ゆっくり点滅
  else on = true;
  digitalWrite(LED_PIN, on ? HIGH : LOW);
}

static void printStatus() {
  LOG("[status] wifi=%s ip=%s rssi=%d api=%s fails=%lu state=%s host=%s mc=%s wol_sent=%lu",
      WiFi.status() == WL_CONNECTED ? "up" : "down", WiFi.localIP().toString().c_str(), WiFi.RSSI(),
      API_BASE_URL, (unsigned long)consecutiveFailures, lastState, lastHostUp ? "up" : "down",
      lastMcUp ? "up" : "down", (unsigned long)wolSentCount);
}

static void handleInput(bool wifiOk) {
  if (Serial.available()) {
    switch (Serial.read()) {
      case 'p': nextPollAt = millis(); break;
      case 'w': if (wifiOk) sendWol("serial"); break;
      case 's': printStatus(); break;
      case 'h': LOG("commands: p=poll now, w=send WoL, s=status, h=help / BOOT button = send WoL"); break;
      default: break;
    }
  }
  static uint32_t lastPress = 0;
  if (digitalRead(BOOT_BUTTON_PIN) == LOW && millis() - lastPress > 1000) {
    lastPress = millis();
    if (wifiOk) sendWol("button");
  }
}

// ---------------------------------------------------------------- setup / loop
void setup() {
  Serial.begin(115200);
  delay(300);
  pinMode(LED_PIN, OUTPUT);
  pinMode(BOOT_BUTTON_PIN, INPUT_PULLUP);
  setupWatchdog();
  LOG("=== home-server ESP32 agent ===");

  if (!parseMac(TARGET_MAC, targetMac)) halt("invalid TARGET_MAC");
  if (!targetIp.fromString(TARGET_IP)) halt("invalid TARGET_IP");
  if (!broadcastIp.fromString(BROADCAST_IP)) halt("invalid BROADCAST_IP");
  LOG("api=%s target=%s mac=%s bcast=%s", API_BASE_URL, TARGET_IP, TARGET_MAC, BROADCAST_IP);
  if (String(API_BASE_URL).startsWith("http://")) LOG("[warn] API は平文 HTTP です（ローカル試験用）");

  startWiFi();
  udp.begin(WOL_PORT);
  configTime(9 * 3600, 0, "ntp.nict.jp", "time.google.com");
  lastApiOkAt = millis();
}

void loop() {
  esp_task_wdt_reset();
  const bool wifiOk = maintainWiFi();
  updateLed(wifiOk);
  handleInput(wifiOk);
  if (wifiOk && static_cast<int32_t>(millis() - nextPollAt) >= 0) pollOnce();
  delay(20);
}
