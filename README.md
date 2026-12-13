# server-orchestration

自宅マイクラサーバーを、使いたいときにリモートから自動起動する仕組み。

```
[Forge MOD] --HTTPS--> [Cloud Run API] <--> [Firestore]
                              ^
                              | ポーリング (HTTPS)
                        [ESP32 (自宅LAN常時稼働)]
                              | WoL マジックパケット (UDP broadcast)
                              v
                 [Ubuntu サーバー 192.168.11.5 / enp2s0]
                              | systemd
                              v
                     [Minecraft (Forge) サーバー]
```

- 進捗: [docs/PROGRESS.md](docs/PROGRESS.md)
- 全体設計: [docs/architecture.md](docs/architecture.md)
- ESP32 WoL テスト手順: [docs/esp32-wol-test.md](docs/esp32-wol-test.md)

## ディレクトリ

| パス | 内容 |
|---|---|
| `esp32/agent/` | ESP32 本番ファームウェア（Cloud Run ポーリング → WoL）— [docs/esp32-agent.md](docs/esp32-agent.md) |
| `esp32/wol-test/` | ESP32 からの WoL 送信テスト用ファームウェア (PlatformIO) |
| `cloud-run/` | Cloud Run API（Node.js + Firestore） |
| `docs/` | 設計・進捗・手順書（MOD 設計: `docs/mod-design.md`） |
