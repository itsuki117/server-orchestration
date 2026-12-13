# ESP32 → WoL 送信テスト手順

目的: ESP32 から送ったマジックパケットでサーバー（192.168.11.5 / enp2s0）が起動することを確認する。
（スマホからの WoL 起動は確認済み = サーバー側の BIOS / NIC 設定は OK という前提）

## 1. 準備

### サーバーの MAC アドレスを控える
```bash
ip link show enp2s0 | awk '/link\/ether/ {print $2}'
```

### ファームウェア設定
```bash
cd esp32/wol-test
cp include/secrets.example.h include/secrets.h
# secrets.h を編集: WIFI_SSID / WIFI_PASSWORD / TARGET_MAC
```
- ESP32 は **2.4GHz の SSID** に接続すること（5GHz 不可）
- ESP32 とサーバーは **同じ L2 セグメント（192.168.11.0/24）** にいること。ゲスト SSID やプライバシーセパレーター有効の SSID だとブロードキャストが届かない

### 書き込み
```bash
pio run -t upload
pio device monitor        # 115200bps
```
（Arduino IDE を使う場合: `src/main.cpp` と `include/secrets.h` をスケッチフォルダに置き、空の `.ino` を作れば動く）

## 2. テスト

起動時に `[info]` で ESP32 の IP / ゲートウェイ / ターゲット MAC が表示される。MAC が正しいか確認。

| # | 手順 | 期待結果 |
|---|---|---|
| T1 | サーバー起動中に `s` | `[status] ... -> UP` （TCP 22 疎通確認ロジックの検証） |
| T2 | サーバーをシャットダウン (`sudo poweroff`) し、`s` | `DOWN` |
| T3 | パケットが届くかをサーバー起動中に確認: サーバーで `sudo tcpdump -i enp2s0 -XX 'udp port 9'` を実行しつつ ESP32 で `w` | 102 バイトの `ffff ffff ffff` + MAC×16 が 6 回見える |
| T4 | サーバー停止状態で `a`（または BOOT ボタン） | `[wake] SUCCESS: server UP after XX.Xs` |
| T5 | サスペンド状態からの復帰（使う予定なら）: `sudo systemctl suspend` 後に `a` | SUCCESS |
| T6 | 電源断（コンセント抜き差し）後の完全停止状態から `a` | SUCCESS（BIOS の「AC 復帰後の WoL」設定次第。NG ならメモ） |

結果は `docs/PROGRESS.md` のテスト記録欄に記入する。

## 3. トラブルシュート

- **T3 でパケットが見えない**
  - ESP32 の IP が 192.168.11.x か確認（`i` コマンド）
  - ルーターのゲスト SSID / 隔離機能（プライバシーセパレーター等）を確認
  - `255.255.255.255` だけ届く／サブネットだけ届く、といった差がないか確認
- **パケットは届くが起動しない（T4 NG, T3 OK）**
  - スマホでは起動できているので、MAC の誤り（`i` で表示される値）をまず疑う
  - シャットダウン後に WoL が無効化されていないか: `sudo ethtool enp2s0 | grep Wake-on` が `g` であること（再起動で `d` に戻る場合は永続化設定を確認）
- **起動はしたが SUCCESS にならない**
  - TCP 22 が開いていない（sshd 未起動 / ufw）。`HEALTHCHECK_PORT` を変更するか `sudo ufw allow from 192.168.11.0/24 to any port 22`
  - 起動待ちの上限は 600 秒（`WAKE_TIMEOUT_MS`）。実機は電源投入から SSH 可能まで約 5 分かかる。さらに遅い場合は延ばす
