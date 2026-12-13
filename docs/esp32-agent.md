# ESP32 本番ファームウェア（`esp32/agent/`）

自宅 LAN に常時置く ESP32 用のファームウェア。Cloud Run を 10 秒ごとにポーリングし、起動要求があれば WoL を送る。

## 動作

| 項目 | 内容 |
|---|---|
| ポーリング | 10 秒ごとに `GET /v1/device/poll?host=up\|down&mc=up\|down`（`Authorization: Bearer DEVICE_TOKEN`） |
| 疎通確認 | ポーリングの直前にサーバーの TCP 22（OS）と 25565（Minecraft）に接続を試みる（各 1.5 秒） |
| WoL | 応答が `{"command":"wake"}` なら、`192.168.11.255` と `255.255.255.255` に各 3 回送る。waking 中は API が 30 秒ごとに再送を指示する |
| API 失敗時 | 次回までの間隔を 20 → 40 → 60 秒（上限）と延ばす。成功したら 10 秒に戻す。30 分失敗し続けたら再起動 |
| Wi-Fi 切断時 | 自動再接続。30 秒戻らなければ接続し直し、5 分戻らなければ再起動 |
| 固まったとき | タスクウォッチドッグ（60 秒）で再起動 |
| HTTPS | `https://` の URL ならルート CA（GTS Root R1/R3/R4、`include/root_ca.h`）で証明書を検証する。`http://` はローカル試験用 |
| LED（GPIO2） | 点灯 = 正常 / ゆっくり点滅 = API エラー / 速い点滅 = Wi-Fi 切断 |
| BOOT ボタン | API を介さず、その場で WoL を送る（非常用） |
| シリアル（115200） | `p` 今すぐポーリング / `w` WoL 送信 / `s` 状態表示 / `h` ヘルプ |

パラメータは `include/config.h`、接続先と秘密情報は `include/secrets.h`（git 管理外）。

## ローカル API で試験する（GCP なし）

### 1. PC でローカル API を起動
```bash
cd cloud-run
npm install
npm run dev
```
起動時に `ESP32 の API_BASE_URL 候補: "http://192.168.11.xx:8080"` と表示される。トークンは開発用の固定値（`dev-client` / `dev-server` / `dev-device`）。
- Windows では初回に「ファイアウォールで node.js をブロックしますか」と聞かれるので、**プライベートネットワークで許可**する
- 状態はメモリ上のみ。API を再起動すると停止状態に戻る

### 2. ESP32 に書き込み
```bash
cd esp32/agent
cp include/secrets.example.h include/secrets.h
# secrets.h: WIFI_*, TARGET_MAC はテスト版と同じ値。
#   API_BASE_URL = 手順 1 で表示された URL, DEVICE_TOKEN = "dev-device"
pio run -t upload && pio device monitor
```

### 3. 試験項目
別のターミナルで `cd cloud-run` し、`npm run client -- <コマンド>` で起動要求などを送る。

| # | 手順 | 期待結果 |
|---|---|---|
| A1 | ESP32 起動 | モニタに `[wifi] connected`、API のログに 10 秒ごとに `device poll host=... mc=...`。`npm run client -- status` で `deviceOnline: true` |
| A2 | サーバー停止状態で `npm run client -- start` | 10 秒以内に ESP32 が `[wol] sent (api)`。30 秒ごとに再送される。約 5 分でサーバーが起動し、`[check] host=up` → 状態は `starting` |
| A3 | A2 の後、`npm run client -- report running Steve` | 状態が `running`。（MC の自動起動はフェーズ 3 で作るので、ここでは手動報告で代用する） |
| A4 | API を Ctrl+C で止める → 1〜2 分後に `npm run dev` で再起動 | ESP32 は `[api] failure #n, retry in 20s/40s/60s`、LED がゆっくり点滅する。API が戻ると `[api] recovered`、LED が点灯する |
| A5 | ルーターの Wi-Fi を一時的に切る（または ESP32 を電波の届かない所へ） | LED が速く点滅し、復帰後に自動で再接続する。5 分以上切れたままなら再起動してから再接続する |
| A6 | `secrets.h` の `DEVICE_TOKEN` をわざと間違えて書き込む | `[api] 401 unauthorized: DEVICE_TOKEN が…` |
| A7 | BOOT ボタンを押す | `[wol] sent (button)`（API がなくても動く） |

結果は [PROGRESS.md](PROGRESS.md) のテスト記録に記入する。

## 本番への切り替え（Cloud Run デプロイ後）
`secrets.h` を次のように書き換えて再書き込みする:
- `API_BASE_URL` = Cloud Run の URL（`https://…run.app`）
- `DEVICE_TOKEN` = Secret Manager の `DEVICE_TOKEN` の値

## 開発メモ
- 応答 JSON の解析は依存ライブラリなしの小さな関数（`include/json_extract.h`）で行う。ホストでテストできる:
  `cd esp32/agent/test && g++ -std=c++17 -Wall -Wextra -Werror -I../include test_json_extract.cpp -o t && ./t`
- ルート CA の期限は 2036 年。Google がルートを変更した場合は `root_ca.h` を更新する
