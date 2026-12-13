# 進捗管理

最終更新: 2026-12-13

凡例: ✅ 完了 / 🔄 進行中 / ⬜ 未着手 / ⏸ 保留

## サマリ

| フェーズ | 内容 | 状態 |
|---|---|---|
| 1 | サーバー側 WoL 設定 | ✅ |
| 2 | ESP32 → WoL 送信テスト | ✅ 2026-12-13 実機で起動確認 |
| 3 | サーバー側: Minecraft 自動起動 (systemd) | ⬜ |
| 4 | Cloud Run API + Firestore | 🔄 API 実装・テスト済み、デプロイ待ち（要確認） |
| 5 | ESP32 本番ファームウェア（ポーリング → WoL → 状態報告） | ⬜ |
| 6 | Forge MOD（起動リクエスト・状態表示） | 🔄 設計済み（[mod-design.md](mod-design.md)）、実装待ち |
| 7 | 自動停止（無人時シャットダウン）・状態報告 | ⬜ |
| 8 | 結合テスト・運用 | ⬜ |

## フェーズ詳細

### 1. サーバー側 WoL 設定 ✅
- [x] BIOS / NIC で WoL 有効化（Ubuntu, enp2s0, 192.168.11.5）
- [x] スマホアプリから WoL 起動確認

### 2. ESP32 → WoL 送信テスト ✅
- [x] テスト用ファームウェア作成 (`esp32/wol-test`) — WoL 送信 / TCP 22 による起動確認 / シリアル & BOOT ボタン操作
- [x] ビルド確認（ESP32 Arduino core でコンパイル OK、警告なし）
- [x] `secrets.h` 作成（Wi-Fi・サーバー MAC 70:85:C2:70:27:5A、ブロードキャスト 192.168.11.255、ポート 9）— git 管理外
- [x] 実機書き込み（ローカル PC から PlatformIO、CP210x / COM3）
- [x] ESP32 からの WoL で電源オフ状態のサーバーが起動することを確認（2026-12-13）
- 実施したテストは下の「テスト記録」のとおり。T1〜T3・T5・T6 は未実施（手順: [esp32-wol-test.md](esp32-wol-test.md)）
- メモ: 最初の Wi-Fi タイムアウトは、`secrets.h` 編集後に再書き込みしていなかったのが原因。再書き込みで解消

### 3. Minecraft 自動起動 ⬜
- [ ] Forge サーバーを systemd ユニット化（起動時に自動起動、`Restart=on-failure`）
- [ ] 起動完了判定の方法を決める（25565 の疎通 or ログ監視）
- [ ] 静的 IP / DHCP 予約の確認（192.168.11.5 固定）

### 4. Cloud Run API + Firestore 🔄
- [x] API 実装（`cloud-run/`、Node 22 + Express + Firestore）— 仕様: [cloud-run/README.md](../cloud-run/README.md)
  - クライアント MOD: `GET /v1/status`, `POST /v1/start`（共有の合言葉）
  - ESP32: `GET /v1/device/poll?host=&mc=`（デバイストークン）
  - サーバー MOD: `POST /v1/server/report`（サーバートークン。合言葉が漏れても状態を偽装されないよう分離）
- [x] 状態遷移・タイムアウト・WoL 再送・Firestore 書き込み抑制（無料枠対策）を実装
- [x] WoL 後の起動タイムアウトを 5 分 → 10 分に延長（実機の起動に約 5 分かかるため）
- [x] テスト 19 件パス（状態遷移 / HTTP / Firestore ラッパー）、メモリストアでのローカル起動確認
- [ ] Docker イメージのビルド確認（作業環境に Docker デーモンがなく未実施。Cloud Build でビルドされる）
- [ ] GCP プロジェクト決定・Firestore (Native) 作成 ← **要確認**
- [ ] Secret Manager にトークン 3 種登録・サービスアカウント作成 ← **要確認**
- [ ] デプロイ（asia-northeast1, min-instances=0, max-instances=1）← **要確認**

### 5. ESP32 本番ファームウェア ⬜
- [ ] Cloud Run ポーリング（HTTPS）
- [ ] `GET /v1/device/poll?host=&mc=` を 10 秒間隔で送る（TCP 22 / 25565 の疎通を添える）→ `command: wake` なら WoL
- [ ] Wi-Fi 切断時の再接続・ウォッチドッグ
- [ ] (任意) OTA 更新

### 6. Forge MOD ⬜
- [x] MC / modpack バージョン決定: Minecraft 1.20.1 / DeceasedCraft 5.10.16
- 構成: MOD はクライアントとサーバーの両方に入れる。MOD → Cloud Run の認証は共有の合言葉（[決定事項](#決定事項)）
- [x] 設計（[mod-design.md](mod-design.md)）: クライアント UI / ポーリング、サーバー状態報告、無人自動停止、設定項目
- [ ] Forge MDK 1.20.1 でプロジェクト作成（ビルドは手元 PC。作業環境から Forge maven に接続不可）
- [ ] クライアント: マルチプレイ画面に起動ボタン・状態表示 → `POST /v1/start`, `GET /v1/status`
- [ ] サーバー: `POST /v1/server/report`（starting / running / stopping / stopped・プレイヤー一覧）
- [ ] DeceasedCraft 5.10.16 の modpack に追加して動作確認

### 7. 自動停止 ⬜
- [ ] サーバー MOD: 無人 15 分で予告 → フラグファイル作成 → `server.halt`
- [ ] systemd `ExecStopPost=+/usr/local/bin/mc-auto-poweroff` でフラグがあれば `poweroff`
- [ ] 検討: MC だけ手動停止された状態で起動リクエストが来たときの扱い（mod-design.md「既知の制約」）

### 8. 結合テスト ⬜

## テスト記録

### ESP32 WoL テスト
| # | 内容 | 日付 | 結果 | 所要時間 / メモ |
|---|---|---|---|---|
| T1 | 起動中 `s` → UP | | 未実施 | |
| T2 | 停止中 `s` → DOWN | | 未実施 | |
| T3 | tcpdump でパケット到達確認 | | 未実施 | |
| T4 | 停止状態から `a` で起動 | 2026-12-13 | ✅ 起動 OK（起動待ちは 180 秒でタイムアウト） | ESP32 が Wi-Fi 接続 → 起動待ちをする操作（`a` または BOOT ボタン）で WoL 送信 → 電源オフのサーバー（192.168.11.5 / 70:85:C2:70:27:5A）が起動。モニタは `[wake] ... 177s` → `[wake] FAILED: timeout`（当時の上限 180 秒）。起動にかかる時間は体感で約 5 分、その後 SSH（22）が開いてログインもできた。タイムアウトの原因は起動が 180 秒より遅いこと（遅い理由は本人談: 機器が古い、過去のジョブが残っている）。→ ESP32 テストファームの待ち上限と Cloud Run の起動タイムアウトを 10 分（600 秒）に延長。600 秒での再テストは未実施 |
| T5 | サスペンドから復帰 | | 未実施 | |
| T6 | 電源断後から起動 | | 未実施 | |

参考（フェーズ 1）: スマホアプリからの WoL（ブロードキャスト 192.168.11.255、ポート 9）で起動成功（ESP32 テストより前に実施）。

## 決定事項
- 2026-12-13: Minecraft 1.20.1 / DeceasedCraft 5.10.16 で確定
- 2026-12-13: MOD はクライアントとサーバーの両方に入れる
- 2026-12-13: MOD → Cloud Run の認証は共有の合言葉（共有シークレット）

## 未決事項
[architecture.md の未決事項](architecture.md#未決事項) を参照。

## 変更履歴
- 2026-12-13: リポジトリ構成・設計ドキュメント作成、ESP32 WoL テストファームウェア作成
- 2026-12-13: ESP32 WoL 実機テスト（T4）成功、フェーズ 2 完了。MC / modpack・MOD 構成・MOD 認証方式を決定
- 2026-12-13: Cloud Run API 実装・テスト（フェーズ 4 デプロイ前まで）、MOD 設計書作成
- 2026-12-13: 実機の起動に約 5 分かかることが判明。Cloud Run の WoL 後タイムアウトと ESP32 テストファームの待ち上限を 10 分に延長
