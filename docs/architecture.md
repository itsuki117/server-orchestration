# 全体設計

## 起動フロー

1. プレイヤーが Forge MOD（クライアント側）の「サーバー起動」操作を行う
2. MOD が Cloud Run の API に起動リクエストを送る（`POST /start`）
3. Cloud Run が Firestore の状態ドキュメントを `requested` に更新
4. ESP32 が Cloud Run を定期ポーリングし、`requested` を検知
5. ESP32 が LAN 内に WoL マジックパケットをブロードキャスト
6. サーバーが起動 → systemd で Minecraft サーバーが自動起動
7. ESP32 がサーバーの起動（TCP 25565 疎通）を確認し、Cloud Run に `running` を報告
8. MOD が状態をポーリングし、`running` になったら接続

停止側（後回し可）: サーバー側で無人状態が一定時間続いたら Minecraft 停止 → `systemctl suspend` / `poweroff`、Cloud Run に `stopped` を報告。

## 状態モデル（Firestore `servers/home`）

| フィールド | 例 | 説明 |
|---|---|---|
| `state` | `stopped` / `requested` / `waking` / `running` / `stopping` | 現在状態 |
| `requestedAt` | timestamp | 最終起動リクエスト時刻 |
| `requestedBy` | string | リクエストしたプレイヤー |
| `lastHeartbeat` | timestamp | ESP32 の最終ポーリング時刻（ESP32 死活監視） |
| `updatedAt` | timestamp | 最終更新 |

## 設計判断

- **ESP32 は Firestore に直接つながず Cloud Run 経由にする**
  Firestore SDK/認証を ESP32 に載せるのは重い。Cloud Run に `GET /device/poll` と `POST /device/report` を用意し、デバイストークン（ヘッダ）で認証する。
- **ESP32 側はポーリング方式**（自宅側のポート開放不要）。間隔は 5〜10 秒程度、Cloud Run は最小インスタンス 0 でも十分。
- **WoL はサブネットブロードキャスト（192.168.11.255）と 255.255.255.255 の両方へ複数回送信**して取りこぼしを防ぐ。
- **MOD 側の認証**: 共有の合言葉（共有シークレット）で確定（2026-12-13）。

## 未決事項

- [x] Forge のバージョン（MC / Forge バージョン）→ Minecraft 1.20.1 / DeceasedCraft 5.10.16 で確定（2026-12-13）
- [x] MOD はクライアント MOD のみか、サーバー側 MOD（自動停止・状態報告）も作るか → クライアントとサーバーの両方に入れる（2026-12-13）
- [x] MOD の認証方式 → 共有の合言葉（2026-12-13）
- [ ] GCP プロジェクト / リージョン（asia-northeast1 想定）
