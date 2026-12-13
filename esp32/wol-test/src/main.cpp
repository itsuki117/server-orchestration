// ESP32 → 自宅サーバー WoL 送信テスト
//
// 操作（シリアルモニタ 115200bps、改行コードは任意）:
//   w : マジックパケットを送信するだけ
//   s : サーバーの状態確認（TCP HEALTHCHECK_PORT への接続可否）
//   a : WoL を送信し、起動するまで最大 WAKE_TIMEOUT_MS 監視して所要時間を表示
//   i : ネットワーク情報を表示
//   h : ヘルプ
// BOOT ボタン（GPIO0）を押すと 'a' と同じ動作をします。

#include <Arduino.h>
#include <WiFi.h>
#include <WiFiUdp.h>

#if __has_include("secrets.h")
#include "secrets.h"
#else
#error "include/secrets.h がありません。secrets.example.h をコピーして作成してください"
#endif

static constexpr int BOOT_BUTTON_PIN = 0;
static constexpr uint32_t WAKE_TIMEOUT_MS = 600000;  // 起動待ちの上限（実機は約 5 分かかるため 10 分）
static constexpr uint32_t POLL_INTERVAL_MS = 3000;
static constexpr int PACKET_REPEAT = 3;              // 取りこぼし対策で複数回送る

static WiFiUDP udp;
static uint8_t targetMac[6];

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

static void connectWiFi() {
  if (WiFi.status() == WL_CONNECTED) return;
  Serial.printf("[wifi] connecting to %s", WIFI_SSID);
  WiFi.mode(WIFI_STA);
  WiFi.setSleep(false);  // 省電力モードだとブロードキャスト送信が不安定になることがある
  WiFi.begin(WIFI_SSID, WIFI_PASSWORD);
  uint32_t start = millis();
  while (WiFi.status() != WL_CONNECTED) {
    if (millis() - start > 20000) {
      Serial.println("\n[wifi] timeout, retrying");
      WiFi.disconnect(true);
      delay(1000);
      WiFi.begin(WIFI_SSID, WIFI_PASSWORD);
      start = millis();
    }
    Serial.print('.');
    delay(500);
  }
  Serial.printf("\n[wifi] connected: ip=%s rssi=%ddBm\n",
                WiFi.localIP().toString().c_str(), WiFi.RSSI());
}

static bool sendTo(const IPAddress &dst, const uint8_t *pkt, size_t len) {
  if (!udp.beginPacket(dst, WOL_PORT)) return false;
  udp.write(pkt, len);
  return udp.endPacket() == 1;
}

static void sendWol() {
  connectWiFi();
  // マジックパケット: FF x6 + MAC x16 = 102 bytes
  uint8_t pkt[102];
  memset(pkt, 0xFF, 6);
  for (int i = 0; i < 16; i++) memcpy(pkt + 6 + i * 6, targetMac, 6);

  IPAddress subnetBcast;
  subnetBcast.fromString(BROADCAST_IP);
  const IPAddress limitedBcast(255, 255, 255, 255);

  for (int n = 0; n < PACKET_REPEAT; n++) {
    bool ok1 = sendTo(subnetBcast, pkt, sizeof(pkt));
    bool ok2 = sendTo(limitedBcast, pkt, sizeof(pkt));
    Serial.printf("[wol] #%d -> %s:%d %s, 255.255.255.255:%d %s\n", n + 1, BROADCAST_IP,
                  WOL_PORT, ok1 ? "ok" : "FAIL", WOL_PORT, ok2 ? "ok" : "FAIL");
    delay(100);
  }
}

static bool isServerUp() {
  connectWiFi();
  WiFiClient client;
  IPAddress ip;
  ip.fromString(TARGET_IP);
  bool up = client.connect(ip, HEALTHCHECK_PORT, 1500);
  client.stop();
  return up;
}

static void printStatus() {
  bool up = isServerUp();
  Serial.printf("[status] %s:%d -> %s\n", TARGET_IP, HEALTHCHECK_PORT, up ? "UP" : "DOWN");
}

static void wakeAndWait() {
  if (isServerUp()) {
    Serial.println("[wake] server is already UP, sending WoL anyway");
  }
  sendWol();
  uint32_t start = millis();
  Serial.printf("[wake] waiting for %s:%d (timeout %lus)\n", TARGET_IP, HEALTHCHECK_PORT,
                (unsigned long)(WAKE_TIMEOUT_MS / 1000));
  while (millis() - start < WAKE_TIMEOUT_MS) {
    if (isServerUp()) {
      Serial.printf("[wake] SUCCESS: server UP after %.1fs\n", (millis() - start) / 1000.0);
      return;
    }
    Serial.printf("[wake]   ... %lus\n", (unsigned long)((millis() - start) / 1000));
    delay(POLL_INTERVAL_MS);
  }
  Serial.println("[wake] FAILED: timeout. docs/esp32-wol-test.md のトラブルシュートを参照");
}

static void printInfo() {
  connectWiFi();
  Serial.printf("[info] esp32 ip=%s gw=%s mask=%s rssi=%ddBm\n",
                WiFi.localIP().toString().c_str(), WiFi.gatewayIP().toString().c_str(),
                WiFi.subnetMask().toString().c_str(), WiFi.RSSI());
  Serial.printf("[info] target mac=%02X:%02X:%02X:%02X:%02X:%02X ip=%s bcast=%s port=%d\n",
                targetMac[0], targetMac[1], targetMac[2], targetMac[3], targetMac[4],
                targetMac[5], TARGET_IP, BROADCAST_IP, WOL_PORT);
}

static void printHelp() {
  Serial.println("commands: w=send WoL, s=status, a=WoL+wait, i=info, h=help / BOOT button = a");
}

void setup() {
  Serial.begin(115200);
  delay(500);
  Serial.println("\n=== ESP32 WoL test ===");
  pinMode(BOOT_BUTTON_PIN, INPUT_PULLUP);
  if (!parseMac(TARGET_MAC, targetMac)) {
    Serial.printf("[error] invalid TARGET_MAC: %s\n", TARGET_MAC);
    while (true) delay(1000);
  }
  connectWiFi();
  udp.begin(WOL_PORT);
  printInfo();
  printHelp();
}

void loop() {
  if (WiFi.status() != WL_CONNECTED) connectWiFi();

  if (Serial.available()) {
    char c = Serial.read();
    switch (c) {
      case 'w': sendWol(); break;
      case 's': printStatus(); break;
      case 'a': wakeAndWait(); break;
      case 'i': printInfo(); break;
      case 'h': printHelp(); break;
      default: break;  // 改行などは無視
    }
  }

  static uint32_t lastPress = 0;
  if (digitalRead(BOOT_BUTTON_PIN) == LOW && millis() - lastPress > 1000) {
    lastPress = millis();
    Serial.println("[button] BOOT pressed");
    wakeAndWait();
  }
  delay(10);
}
