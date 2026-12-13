# 進捗管理

最終更新: 2026-12-13

凡例: ✅ 完了 / 🔄 進行中 / ⬜ 未着手 / ⏸ 保留

## サマリ

| フェーズ | 内容 | 状態 |
|---|---|---|
| 1 | サーバー側 WoL 設定 | ✅ |
| 2 | ESP32 → WoL 送信テスト | 🔄 ファームウェア作成済み・実機テスト待ち |
| 3 | サーバー側: Minecraft 自動起動 (systemd) | ⬜ |
| 4 | Cloud Run API + Firestore | ⬜ |
| 5 | ESP32 本番ファームウェア（ポーリング → WoL → 状態報告） | ⬜ |
| 6 | Forge MOD（起動リクエスト・状態表示） | ⬜ |
| 7 | 自動停止（無人時シャットダウン）・状態報告 | ⬜ |
| 8 | 結合テスト・運用 | ⬜ |

## フェーズ詳細

### 1. サーバー側 WoL 設定 ✅
- [x] BIOS / NIC で WoL 有効化（Ubuntu, enp2s0, 192.168.11.5）
- [x] スマホアプリから WoL 起動確認

### 2. ESP32 → WoL 送信テスト 🔄
- [x] テスト用ファームウェア作成 (`esp32/wol-test`) — WoL 送信 / TCP 22 による起動確認 / シリアル & BOOT ボタン操作
- [x] ビルド確認（ESP32 Arduino core でコンパイル OK、警告なし）
- [ ] `secrets.h` 作成（Wi-Fi・サーバー MAC）
- [ ] 実機書き込み
- [ ] T1〜T6 実施（手順: [esp32-wol-test.md](esp32-wol-test.md)）

### 3. Minecraft 自動起動 ⬜
- [ ] Forge サーバーを systemd ユニット化（起動時に自動起動、`Restart=on-failure`）
- [ ] 起動完了判定の方法を決める（25565 の疎通 or ログ監視）
- [ ] 静的 IP / DHCP 予約の確認（192.168.11.5 固定）

### 4. Cloud Run API + Firestore ⬜
- [ ] GCP プロジェクト・Firestore (Native) 作成
- [ ] API: `POST /start`, `GET /status`（MOD 用）
- [ ] API: `GET /device/poll`, `POST /device/report`（ESP32 用、デバイストークン認証）
- [ ] デプロイ（asia-northeast1, min-instances=0）

### 5. ESP32 本番ファームウェア ⬜
- [ ] Cloud Run ポーリング（HTTPS）
- [ ] `requested` 検知 → WoL → 25565 疎通確認 → `running` 報告
- [ ] Wi-Fi 切断時の再接続・ウォッチドッグ
- [ ] (任意) OTA 更新

### 6. Forge MOD ⬜
- [ ] MC / Forge バージョン決定
- [ ] 起動ボタン（マルチプレイ画面）→ `POST /start`
- [ ] 状態表示（stopped / waking / running）

### 7. 自動停止 ⬜
- [ ] 無人 N 分でサーバー停止 → `poweroff` or `suspend`
- [ ] 停止を Cloud Run に報告

### 8. 結合テスト ⬜

## テスト記録

### ESP32 WoL テスト
| # | 内容 | 日付 | 結果 | 所要時間 / メモ |
|---|---|---|---|---|
| T1 | 起動中 `s` → UP | | | |
| T2 | 停止中 `s` → DOWN | | | |
| T3 | tcpdump でパケット到達確認 | | | |
| T4 | 停止状態から `a` で起動 | | | |
| T5 | サスペンドから復帰 | | | |
| T6 | 電源断後から起動 | | | |

## 未決事項
[architecture.md の未決事項](architecture.md#未決事項) を参照。

## 変更履歴
- 2026-12-13: リポジトリ構成・設計ドキュメント作成、ESP32 WoL テストファームウェア作成
