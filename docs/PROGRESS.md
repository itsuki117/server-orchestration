# 進捗管理

最終更新: 2026-12-14

凡例: ✅ 完了 / 🔄 進行中 / ⬜ 未着手 / ⏸ 保留

## サマリ

| フェーズ | 内容 | 状態 |
|---|---|---|
| 1 | サーバー側 WoL 設定 | ✅ |
| 2 | ESP32 → WoL 送信テスト | ✅ 2026-12-13 実機で起動確認 |
| 3 | サーバー側: Minecraft 自動起動 (systemd) | ✅ 2026-12-14 systemd で電源投入から自動起動 |
| 4 | Cloud Run API + Firestore | ✅ 2026-12-13 デプロイ済み（home-server-517607 / asia-northeast1） |
| 5 | ESP32 本番ファームウェア（ポーリング → WoL → 状態報告） | 🔄 本番 API に向けて書き込み済み・通しテストで WoL 送信を確認。A3/A5/A7 は未実施 |
| 6 | Forge MOD（接続を押したら起動・状態報告） | 🔄 サーバー側は導入・確認済み。クライアント側は v0.3.1（2026-12-14、一覧でオンラインに見せる・起動待ちの画面）。本人の試験と友達への配布は本人待ち |
| 7 | 自動停止（無人時シャットダウン）・状態報告 | ✅ 2026-12-14 実機で無人停止 → 電源オフを確認 |
| 8 | 結合テスト・運用 | ⬜ |

## フェーズ詳細

### 1. サーバー側 WoL 設定 ✅
- [x] BIOS / NIC で WoL 有効化（Ubuntu, enp2s0, 192.168.11.5）
- [x] スマホアプリから WoL 起動確認

#### サーバー本体の整備（2026-12-13、本人作業・本人報告）
Ubuntu 24.04（ホスト名 looz117）。
- 起動の遅さの原因: 故障した SSD（PALIT PH120。`ata3 hardreset failed` / I/O error）への接続待ちが毎回発生していた。外したら OS 起動時の黒画面が大幅に短縮
- OS 本体は HDD（TOSHIBA 1TB）上の LVM だったため、新しい SSD（ADATA SX900 120GB）へ `pvmove` で移行（`ubuntu-vg/ubuntu-lv` 100G、使用 31G）。HDD の `sdb3` は VG から外した
  - `/boot` は HDD（`sdb2`）に残っており、起動も HDD から（レガシー BIOS）なので HDD は外せない
- `/etc/fstab` の `/mnt/media`（つながっていない NTFS ディスク）で 90 秒待っていたため、その行をコメントアウト（元は `/etc/fstab.bak`）
- 結果: kernel 2.3s、`graphical.target` 8.8s（以前は kernel 17s + userspace 1m33s）

### 2. ESP32 → WoL 送信テスト ✅
- [x] テスト用ファームウェア作成 (`esp32/wol-test`) — WoL 送信 / TCP 22 による起動確認 / シリアル & BOOT ボタン操作
- [x] ビルド確認（ESP32 Arduino core でコンパイル OK、警告なし）
- [x] `secrets.h` 作成（Wi-Fi・サーバー MAC 70:85:C2:70:27:5A、ブロードキャスト 192.168.11.255、ポート 9）— git 管理外
- [x] 実機書き込み（ローカル PC から PlatformIO、CP210x / COM3）
- [x] ESP32 からの WoL で電源オフ状態のサーバーが起動することを確認（2026-12-13）
- 実施したテストは下の「テスト記録」のとおり。T1〜T3・T5・T6 は未実施（手順: [esp32-wol-test.md](esp32-wol-test.md)）
- メモ: 最初の Wi-Fi タイムアウトは、`secrets.h` 編集後に再書き込みしていなかったのが原因。再書き込みで解消

### 3. Minecraft 自動起動 ✅
- [x] DeceasedCraft サーバーをサーバー機へ移設（2026-12-13、本人）
  - メイン PC の GDLauncher のサーバーフォルダを tar + scp で `/home/minecraft/deceasedcraft` へ（所有者 `minecraft`、Forge 47.4.0、Java 21、ワールド込み）
  - `user_jvm_args.txt` を `-Xms2G -Xmx5G` に変更（サーバーの RAM が 7.5GB のため。元は 8G）
- [x] 手動起動の確認: `sudo -u minecraft ./run.sh nogui` で約 107 秒でロード完了（本人）
- [x] ufw で 25565/tcp を許可。LAN 内から接続 OK（本人）
- [x] 外部公開: ルーター（TP-Link）で外部の別ポート → 192.168.11.5:25565 を転送。ESP32 / Cloud Run が 25565 を見るので `server-port` は 25565 のまま。友人全員が外から接続できた（本人）
  - 1 人が registry 同期エラーで弾かれたが、クライアント再起動で解消。原因は不明
- [x] Forge サーバーを systemd ユニット化（2026-12-14、本人作業・本人報告）
  - `/etc/systemd/system/minecraft.socket`: `ListenFIFO=/run/minecraft.stdin`（所有者 `minecraft`、`0660`、`RemoveOnStop`）
  - `/etc/systemd/system/minecraft.service`: `User=minecraft`、`WorkingDirectory=/home/minecraft/deceasedcraft`、`ExecStart` は `run.sh nogui`、`StandardInput=socket`、ログは journal。`ExecStop` で FIFO に `stop` を送り、`MAINPID` が終わるまで待つ。`TimeoutStopSec=180`、`Restart=on-failure`、`RestartSec=15`。enable 済み。docker は待たずに並行して起動する
  - コマンド送信: `echo "say X" | sudo tee /run/minecraft.stdin`、ログ: `journalctl -u minecraft`
  - 確認（本人）: コマンド送信 OK、`stop` でチャンクを保存してから正常終了、OS 再起動後に MC が自動で起動して接続できた
- [ ] 起動完了判定の方法を決める（25565 の疎通 or ログ監視）
- [ ] 静的 IP / DHCP 予約の確認（192.168.11.5 固定）

### 4. Cloud Run API + Firestore ✅
- [x] API 実装（`cloud-run/`、Node 22 + Express + Firestore）— 仕様: [cloud-run/README.md](../cloud-run/README.md)
  - クライアント MOD: `GET /v1/status`, `POST /v1/start`（共有の合言葉）
  - ESP32: `GET /v1/device/poll?host=&mc=`（デバイストークン）
  - サーバー MOD: `POST /v1/server/report`（サーバートークン。合言葉が漏れても状態を偽装されないよう分離）
- [x] 状態遷移・タイムアウト・WoL 再送・Firestore 書き込み抑制（無料枠対策）を実装
- [x] WoL 後の起動タイムアウトを 5 分 → 10 分に延長（実機の起動に約 5 分かかるため）
- [x] テスト 19 件パス（状態遷移 / HTTP / Firestore ラッパー）、メモリストアでのローカル起動確認
- [ ] Docker イメージのビルド確認（作業環境に Docker デーモンがなく未実施。Cloud Build でビルドされる）
- [x] GCP プロジェクト `home-server-517607`、課金・API 有効化、Firestore `(default)`（ネイティブモード / asia-northeast1）作成（2026-12-13、本人）
- [x] Secret Manager に鍵 3 つ（`CLIENT_SECRET` / `SERVER_TOKEN` / `DEVICE_TOKEN`）を登録、サービスアカウント `home-server-api` 作成・権限付与（2026-12-13、本人）
- [x] Cloud Run `home-server-api`（asia-northeast1）へデプロイ（2026-12-13、本人）
  - 初回は Cloud Build が使う Compute Engine のデフォルトサービスアカウントに `storage.objects.get` がなく失敗。`roles/run.builder` を付けて再デプロイで成功（[README のデプロイ節](../cloud-run/README.md#デプロイ)に追記）
  - 確認: `GET /v1/status`（合言葉あり）OK、`GET /v1/device/poll` が `command: none` / `state: stopped`（本人）。鍵なしの `/v1/status` は 401（ローカル PC から確認）
- [x] ~~既知の制約: MC 自動起動が未作成のため `starting` のまま `start_timeout` になる見込み~~ → フェーズ 3 完了で解消の見込み（通しテストで `running` までの確認は未実施）

### 5. ESP32 本番ファームウェア 🔄
- [x] ファームウェア作成（`esp32/agent/`）— 仕様と試験手順: [esp32-agent.md](esp32-agent.md)
  - 10 秒ごとに `GET /v1/device/poll?host=&mc=`（TCP 22 / 25565 の疎通を添える）→ `command: wake` なら WoL
  - API 失敗時のバックオフ（20 → 40 → 60 秒）、30 分失敗し続けたら再起動
  - Wi-Fi 再接続（30 秒で接続し直し、5 分で再起動）、タスクウォッチドッグ 60 秒
  - HTTPS は GTS ルート CA で証明書を検証。`http://` のローカル API にも対応
  - LED で状態表示、BOOT ボタンで直接 WoL（非常用）
- [x] ビルド確認（ESP32 Arduino core 2.0.9 / 警告なし / フラッシュ 69%）、応答 JSON パーサのホストテスト
- [x] ローカル試験環境: `npm run dev`（Windows 対応・LAN から接続可）、`npm run client -- start|status|report`
- [x] 実機書き込み（ローカル PC から PlatformIO、CP210x / COM3。ビルド: RAM 14.4% / フラッシュ 70.6%）
- [ ] 実機でローカル API に対する試験 A1〜A7 — A1・A4・A6 は OK（2026-12-13）、A2・A3・A5・A7 は未実施（本人が実施。手順は下の「本人が行う試験」）
- メモ: ローカル API（PC 192.168.11.153:8080）へは最初つながらなかった。Windows ファイアウォールが受信を止めていたため。本人が管理者 PowerShell で規則「server-orchestration dev API (8080)」（プライベート / TCP 8080 / 192.168.11.0/24 から）を追加して解消。試験後に本人が規則を削除済み
- [x] Cloud Run デプロイ後、`API_BASE_URL`（https の Cloud Run URL）と `DEVICE_TOKEN` を本番値にして再書き込み（2026-12-13、本人）。起動時に `[state] ? -> stopped`
- [ ] (任意) OTA 更新

### 6. Forge MOD 🔄
- [x] MC / modpack バージョン決定: Minecraft 1.20.1 / DeceasedCraft 5.10.16
- 構成: MOD はクライアントとサーバーの両方に入れる。MOD → Cloud Run の認証は共有の合言葉（[決定事項](#決定事項)）
- [x] 設計（[mod-design.md](mod-design.md)）: クライアントの起動の合図、サーバー状態報告、無人自動停止、設定項目
- [x] 2026-12-13 の本人の決定を設計に反映（2026-12-14）: ボタンは置かず、一覧から接続を押してサーバーが応答しないときだけ起動依頼を送る（一覧の ping では起動しない）。無人時の自動停止は 90 分。停止は systemd 経由（MC 停止後に poweroff）
- [x] Forge MDK 1.20.1（Forge 47.4.0、ForgeGradle 6、Gradle 8.8）でプロジェクト作成 → [homeserver-mod/](../homeserver-mod/README.md)（2026-12-14）
  - ビルドはローカル PC。Java の証明書ストアでは HTTPS に失敗するため（gcloud と同じ症状）、`-Djavax.net.ssl.trustStoreType=Windows-ROOT` を付けて実行（README に記載）
  - `displayTest="IGNORE_ALL_VERSION"`: クライアントに MOD がなくても接続でき、一覧に不一致の印も出ない
- [x] クライアント: 接続失敗時に `POST /v1/start` を送り、「サーバーを起動中です。2 分ほどしてからもう一度参加してください」などの案内を出す（v0.2.0、2026-12-14）
  - jar はサーバーと共通の 1 つ（`homeserver-0.2.0.jar`）。クライアント部分はクライアントでだけ読み込む
  - 接続先は Mixin（`ConnectScreen.startConnecting` の入口）で取る。1.20.1 では `getCurrentServer()` で取れないため
  - 動くのは「接続を押した」「接続先が `serverAddresses` と一致」「つながらなかった（`disconnect.genericReason`）」がそろったときだけ。一覧の ping・他のサーバー・入れたうえでの切断では何もしない
  - 合言葉・URL・外部アドレスはクライアントの `config/homeserver-client.toml` で読む（見本だけリポジトリに入れ、本物は gitignore）
  - 単体テスト 30 件パス（サーバー側 17 件 + 接続先の判定・応答の解釈・非同期 HTTP）
  - 開発用クライアント（`runClient -PquickPlay=localhost:25599`）で確認: 閉じたポートへの接続失敗 → Mixin が適用され画面差し替え → ローカル API に `POST /v1/start` → `HTTP 202 (STARTING)`、API ログ `start requested by Dev`。一覧の ping で起動しないことは未確認（本人の試験 4）
- [x] 本人の PC で v0.2.0 を試す（2026-12-14、本人報告）: 192.168.11.5 に接続 → 「サーバーを起動中です…」の画面と「接続エラー: Connection refused」、起動依頼は動いた
- [x] 本人の要望を反映した v0.3.0（2026-12-14）
  - サーバー一覧: 止まっていても（ping が「接続できません」で失敗しても）オンラインに見せる。最後に本物の ping が通ったときの MOTD・バージョン・最大人数・ping 値・Forge 情報を `config/homeserver-serverlist-cache.json` に覚えて出す。人数は 0。覚えたものがなければバニラの既定（「A Minecraft Server」・0/20・30ms）。一覧の ping では起動しない方針はそのまま
  - 接続失敗の画面を「サーバーを起動しています」の読み込み中の画面に変更（段階表示・経過時間）。「サーバー一覧に戻る」の上に「参加する」。参加できるかは 5 秒ごとの本物の ping で判定（API の running はワールド読み込み前に立つため。1.20.1 のサーバーは `loadLevel` の前にポートを開き、status は起動完了後に作られることを javap で確認）
  - 単体テスト 36 件パス。開発用クライアントで確認: 閉じたポートへの接続失敗 → 起動待ちの画面 → `POST /v1/start` 202 → 試験用の偽 status サーバーを立てると ping が通り `ready to join`。「参加する」を押して入ること、一覧でオンラインに見えることは未確認（本人の試験）
- [x] 本人の PC で v0.3.0 を試す（2026-12-14、本人報告）: 一覧で止まっているサーバーが「0/20」と出るまで時間がかかる → v0.3.1 で修正
- [x] v0.3.1（2026-12-14）: ping 中から覚えた見た目を出す（電源が切れたホストへの ping はタイムアウト待ちになるため）。あわせて、まだ ping していない項目（ping の初期値 0・motd なし）を本物として覚えてしまう v0.3.0 の問題を修正。単体テスト 36 件パス。ゲーム内の一覧の表示は未確認
- [ ] 本人の PC で v0.3.1 を試す
- [ ] 友達に jar と設定ファイルを配る
- [x] サーバー: `POST /v1/server/report`（starting / running / stopping / stopped・プレイヤー一覧、60 秒ごと）を実装（2026-12-14）
  - 専用サーバーでだけ動く（シングルプレイ・クライアントでは何もしない）。報告は専用スレッドで送り、API が落ちていてもサーバーを止めない
  - 確認用コマンド `/homeserver status`
  - ビルド OK（`homeserver-0.1.0.jar`、reobf 済み、Java 17）。単体テスト 17 件パス（無人判定 / 報告 JSON / HTTP / 報告キュー）。実際の Forge サーバーでの読み込みは未確認
- [x] サーバーへの導入（2026-12-14、本人。[README の手順](../homeserver-mod/README.md#サーバーへの入れ方) 1〜4 のとおり jar・`mc-auto-poweroff`・drop-in・`config/homeserver-server.toml`（URL とトークン）を配置）。journal に `[homeserver] reports=on idleShutdown=...` が出た（本人報告）
- [ ] DeceasedCraft 5.10.16 の modpack に追加して動作確認

### 7. 自動停止 ✅
- [x] サーバー MOD: 無人 90 分（起動後 15 分は止めない）でログに予告 → 1 分後にフラグファイル `auto-poweroff.flag`（サーバーのフォルダ）作成 → `server.halt(false)`（`/stop` と同じ通常停止）（2026-12-14 実装）
- [x] systemd 側のファイルを用意: [server/systemd/](../server/systemd/) の `mc-auto-poweroff`（フラグがあれば消してから `systemctl poweroff --no-block`）と drop-in `minecraft.service.d/auto-poweroff.conf`（`ExecStartPre` で古いフラグを消す、`ExecStopPost=+` で上のスクリプト）
- [x] 実機試験（2026-12-14、本人。`idleShutdownMinutes = 2` / `bootGraceMinutes = 0`）— 下の表の S1・S2
- [x] 問題の修正: 元の `ExecStop` は MC の状態にかかわらず FIFO に `stop` を書いていたため、MOD が MC を止めた後に `minecraft.socket` のソケット起動で MC が再起動していた。[server/systemd/mc-stop](../server/systemd/mc-stop)（MC が動いているときだけ `stop` を送って終了を待つ）を `/usr/local/bin/mc-stop` に置き、`minecraft.service` を `ExecStop=/usr/local/bin/mc-stop` に変更（本人）
- [ ] 設定を `idleShutdownMinutes = 90` / `bootGraceMinutes = 15` に戻したことの確認（戻すコマンドは案内済み、本人の確認待ち）
- 注意: MC が止まっているときに `/run/minecraft.stdin` へ書くと MC が起動する（ソケット起動）
- [ ] 検討: MC だけ手動停止された状態で起動リクエストが来たときの扱い（mod-design.md「既知の制約」）

### 8. 結合テスト ⬜

## テスト記録

### ESP32 WoL テスト
| # | 内容 | 日付 | 結果 | 所要時間 / メモ |
|---|---|---|---|---|
| T1 | 起動中 `s` → UP | | 未実施 | |
| T2 | 停止中 `s` → DOWN | | 未実施 | |
| T3 | tcpdump でパケット到達確認 | | 未実施 | |
| T4 | 停止状態から `a` で起動 | 2026-12-13 | ✅ 起動 OK（起動待ちは 180 秒でタイムアウト） | （追記: 起動が遅かった主な原因は故障 SSD の接続待ちと fstab の 90 秒待ち。同日に対処済み → [サーバー本体の整備](#サーバー本体の整備2026-12-13本人作業本人報告)）ESP32 が Wi-Fi 接続 → 起動待ちをする操作（`a` または BOOT ボタン）で WoL 送信 → 電源オフのサーバー（192.168.11.5 / 70:85:C2:70:27:5A）が起動。モニタは `[wake] ... 177s` → `[wake] FAILED: timeout`（当時の上限 180 秒）。起動にかかる時間は体感で約 5 分、その後 SSH（22）が開いてログインもできた。タイムアウトの原因は起動が 180 秒より遅いこと（遅い理由は本人談: 機器が古い、過去のジョブが残っている）。→ ESP32 テストファームの待ち上限と Cloud Run の起動タイムアウトを 10 分（600 秒）に延長。600 秒での再テストは未実施 |
| T5 | サスペンドから復帰 | | 未実施 | |
| T6 | 電源断後から起動 | | 未実施 | |

参考（フェーズ 1）: スマホアプリからの WoL（ブロードキャスト 192.168.11.255、ポート 9）で起動成功（ESP32 テストより前に実施）。

### ESP32 本番ファームウェア（ローカル API）
| # | 内容 | 日付 | 結果 | メモ |
|---|---|---|---|---|
| A1 | 起動・10 秒ごとのポーリング | 2026-12-13 | ✅ OK | `[wifi] connected ip=192.168.11.203` → `[state] ? -> stopped`。API ログに `device poll host=down mc=down -> command=none state=stopped` が 10 秒ごと。`npm run client -- status` で `deviceOnline: true`（試験時、サーバーは停止中で host=down） |
| A2 | 起動要求 → WoL → サーバー起動 → starting | | ローカル API では未実施 | 本番 API での通しテスト E1 で、起動要求 → WoL 送信までを確認 |
| A3 | 手動報告で running | | 未実施 | A2 の後に本人が実施 |
| A4 | API 停止 → バックオフ → 復帰 | 2026-12-13 | ✅ OK | API を約 2 分停止。`[api] request failed: connection refused` → `failure #1, retry in 20s` → `#2, retry in 40s` → `#3, retry in 60s`。API 再起動後 `[api] recovered after 3 failures`、`deviceOnline: true` に戻った。LED の点滅は目視未確認 |
| A5 | Wi-Fi 切断 → 再接続 | | 未実施 | ルーターの操作が必要なため本人が実施 |
| A6 | トークン誤り → 401 表示 | 2026-12-13 | ✅ OK | `DEVICE_TOKEN` を `wrong-token` にして書き込み → `[api] 401 unauthorized: DEVICE_TOKEN が API 側と一致していません`、バックオフ 20s → 40s。確認後 `dev-device` に戻して再書き込みし、接続を確認 |
| A7 | BOOT ボタンで直接 WoL | | 未実施 | ボタン操作が必要なため本人が実施 |

#### 本人が行う試験（A2・A3・A5・A7）
準備: PC で `cd cloud-run` → `npm run dev` を起動したままにし、ESP32 をつないで `pio device monitor`（115200）を開く。
- **A2**: サーバーが停止している状態で、別ターミナルの `cloud-run` で `npm run client -- start`。10 秒以内にモニタに `[wol] sent (api)`、30 秒ごとに再送。約 5 分でサーバーが起動し、`[check] host=up` → `npm run client -- status` が `starting`
- **A3**: A2 の後に `npm run client -- report running Steve` → `status` が `running`
- **A5**: ルーターの Wi-Fi を一時的に切る → LED が速く点滅 → 戻すと自動で再接続。5 分以上切れたままなら ESP32 が再起動してから再接続する
- **A7**: ESP32 の BOOT ボタンを押す → `[wol] sent (button)`（API が止まっていても動く）

### 本番 Cloud Run 通しテスト
| # | 内容 | 日付 | 結果 | メモ |
|---|---|---|---|---|
| E1 | サーバー停止状態で PC から `POST /v1/start` → ESP32 が WoL → サーバー起動 | 2026-12-13 | ✅ WoL 送信まで確認 / 起動は本人報告 | ESP32 ログ（本人提供）: `[5] [state] ? -> stopped` → `[215] [state] stopped -> waking` → `[wol] sent (api): 6/6 packets ok` が 215, 245, 275, 305, 345, 375 秒（約 30 秒ごとの再送。345 秒の回だけ 40 秒間隔）。サーバーの起動は本人報告。17:21 JST 時点でローカル PC から 192.168.11.5 に ping 応答あり・SSH（22）と 25565 はまだ閉。`starting` / `running` への遷移は未確認 |

### サーバー MOD・自動停止（実機）
| # | 内容 | 日付 | 結果 | メモ（本人報告） |
|---|---|---|---|---|
| S0 | MOD 導入・設定の読み込み | 2026-12-14 | ✅ OK | journal に `[homeserver] reports=on idleShutdown=...` |
| S1 | 無人 2 分 → 自動停止 → 電源オフ（元の ExecStop） | 2026-12-14 | ⚠ 電源オフまで約 5 分 | 21:56:38 `mc-auto-poweroff ... powering off` → 21:58:23 MC が再起動（ExecStop の `stop` 書き込みでソケット起動）→ シャットダウン処理で停止 |
| S2 | 同上（`ExecStop=/usr/local/bin/mc-stop` に修正後） | 2026-12-14 | ✅ OK | 22:38:52 MC 停止 → 22:38:55 電源オフ（3 秒）。MC の再起動なし |

## 決定事項
- 2026-12-13: Minecraft 1.20.1 / DeceasedCraft 5.10.16 で確定
- 2026-12-13: MOD はクライアントとサーバーの両方に入れる
- 2026-12-13: MOD → Cloud Run の認証は共有の合言葉（共有シークレット）
- 2026-12-13: クライアントに起動ボタンは置かない。一覧から接続を押してサーバーが応答しないときに起動する（一覧の ping では起動しない）
- 2026-12-13: 無人時の自動停止は約 1 時間半（90 分）

## 未決事項
[architecture.md の未決事項](architecture.md#未決事項) を参照。

## 変更履歴
- 2026-12-13: リポジトリ構成・設計ドキュメント作成、ESP32 WoL テストファームウェア作成
- 2026-12-13: ESP32 WoL 実機テスト（T4）成功、フェーズ 2 完了。MC / modpack・MOD 構成・MOD 認証方式を決定
- 2026-12-13: Cloud Run API 実装・テスト（フェーズ 4 デプロイ前まで）、MOD 設計書作成
- 2026-12-13: 実機の起動に約 5 分かかることが判明。Cloud Run の WoL 後タイムアウトと ESP32 テストファームの待ち上限を 10 分に延長
- 2026-12-13: ESP32 本番ファームウェア（`esp32/agent`）とローカル試験環境（`npm run dev` / `npm run client`）を作成
- 2026-12-13: `esp32/agent` を実機に書き込み、ローカル API で A1・A4・A6 を確認（A2・A3・A5・A7 は本人実施待ち）
- 2026-12-13: 本人が GCP にデプロイ（Firestore / Secret Manager / サービスアカウント / Cloud Run）、フェーズ 4 完了。ESP32 を本番 API に向け、通しテスト E1 で起動要求 → WoL 送信を確認
- 2026-12-13: 本人がサーバーの起動を高速化（故障 SSD の取り外し、OS を新 SSD へ移行、fstab の修正）。DeceasedCraft サーバーを移設し、手動起動・LAN / 外部からの接続を確認。systemd 化は未実施
- 2026-12-14: 本人が Minecraft を systemd ユニット化（socket の FIFO でコマンド送信）、フェーズ 3 完了。MOD 設計に 2026-12-13 の決定（ボタンなし・接続で起動、自動停止 90 分、systemd 経由の停止）を反映
- 2026-12-14: サーバー側 MOD（`homeserver-mod`: 状態報告・無人 90 分で停止）と systemd の電源断スクリプトを作成。ビルドと単体テスト OK、サーバーへの導入は本人待ち
- 2026-12-14: 本人がサーバー MOD と systemd の電源断を導入。無人停止 → 電源オフを実機で確認（S1 で見つかった ExecStop によるソケット起動の再起動を `mc-stop` で修正、S2 で 3 秒で電源オフ）。フェーズ 7 完了
- 2026-12-14: クライアント側 MOD（接続に失敗したら起動依頼）を実装、サーバーと共通の jar v0.2.0。単体テスト 30 件、開発用クライアントでローカル API への起動依頼を確認
- 2026-12-14: 本人の PC で クライアント MOD v0.2.0 の起動依頼を確認。要望に合わせて v0.3.0（一覧でオンラインに見せる、起動待ちの画面と「参加する」ボタン）
- 2026-12-14: クライアント MOD v0.3.1（一覧で止まっているサーバーがすぐオンラインに見えるよう、ping 中から覚えた見た目を出す）
