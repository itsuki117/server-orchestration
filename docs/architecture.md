# 全体設計

## 起動フロー

1. プレイヤーが Forge MOD（クライアント側）の「サーバー起動」操作を行う
2. MOD が Cloud Run の API に起動リクエストを送る（`POST /v1/start`、共有の合言葉で認証）
3. Cloud Run が Firestore の状態ドキュメントを `requested` に更新
4. ESP32 が Cloud Run を定期ポーリング（`GET /v1/device/poll`、10 秒間隔）し、`command: wake` を受け取る
5. ESP32 が LAN 内に WoL マジックパケットをブロードキャスト
6. サーバーが起動 → systemd で Minecraft サーバーが自動起動
7. サーバー MOD が `running` を報告する（ESP32 もポーリング時に TCP 22 / 25565 の疎通を送るので、報告がなくても追従できる）
8. MOD が状態をポーリングし、`running` になったら接続

停止側: サーバー MOD が無人状態を検知 → `stopping` を報告して MC を停止 → systemd の `ExecStopPost` で `poweroff`。詳細は [mod-design.md](mod-design.md)。

## 状態モデル（Firestore `servers/home`）

`stopped` / `requested` / `waking` / `starting` / `running` / `stopping` の 6 状態。遷移とタイムアウトは [cloud-run/README.md](../cloud-run/README.md#状態遷移) と `cloud-run/src/state.js` にまとめています。

## 設計判断

- **ESP32 は Firestore に直接つながず Cloud Run 経由にする**
  Firestore SDK/認証を ESP32 に載せるのは重い。Cloud Run に `GET /v1/device/poll` を用意し、デバイストークン（ヘッダ）で認証する。疎通状況はポーリングのクエリで報告する。
- **ESP32 側はポーリング方式**（自宅側のポート開放不要）。間隔は 5〜10 秒程度、Cloud Run は最小インスタンス 0 でも十分。
- **WoL はサブネットブロードキャスト（192.168.11.255）と 255.255.255.255 の両方へ複数回送信**して取りこぼしを防ぐ。
- **認証は 3 種類のトークンに分ける**: クライアント MOD 用の共有の合言葉（起動・閲覧のみ）、サーバー MOD 用、ESP32 用。合言葉が漏れても状態の偽装はできない。

## 決定事項（2026-12-13 確定）

- Minecraft 1.20.1 / Forge（DeceasedCraft 5.10.16）
- MOD はクライアントとサーバーの両方に入れる（[mod-design.md](mod-design.md)）
- MOD → Cloud Run の認証は共有の合言葉

## 未決事項

- [ ] GCP プロジェクト / リージョン（asia-northeast1 想定）
