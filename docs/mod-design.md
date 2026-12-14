# Forge MOD 設計

対象: **Minecraft 1.20.1 / Forge 47.x（DeceasedCraft 5.10.16）**
配布: 1 つの jar を **クライアントとサーバーの両方** に入れる（modpack の `mods/` に追加）。

API の仕様は [cloud-run/README.md](../cloud-run/README.md) を参照。

## 決定事項（2026-12-13、本人）
- **クライアントにボタンは置かない。** 起動の合図は「サーバー一覧から接続を押したとき」。一覧の表示（サーバー一覧の ping）では起動しない。実際に接続しようとしてサーバーが応答しなかったときだけ、合言葉付きで起動依頼を送る
- **無人時の自動停止は約 1 時間半（90 分）**（当初案の 15 分から変更）
- **サーバーの停止は systemd 経由。** MOD は MC を止めるだけで、OS の電源断（poweroff）は MC 停止後に systemd 側で行う

## 構成

```
homeserver-mod/
  src/main/java/<pkg>/
    HomeServerMod.java          @Mod エントリ。専用サーバー / クライアントで別々に登録
    common/ApiClient.java       java.net.http.HttpClient による HTTP（両サイド共通、同期と非同期）
    common/ReportJson.java      API に送る本文を Gson（MC 同梱）で作る
    common/AddressMatcher.java  接続先が設定のアドレスと同じか（MC に依存しない。単体テストあり）
    client/ClientSetup.java     クライアントでだけ呼ぶ初期化
    client/ClientConfig.java    ForgeConfigSpec (CLIENT)
    client/ConnectTracker.java  接続を押した先のアドレスを覚える
    client/ConnectFailureHandler.java   接続失敗の画面を差し替える
    client/ServerStartScreen.java       起動待ちの画面（段階表示・ping・「参加する」）
    client/ServerListPatcher.java       止まっている自宅サーバーを一覧でオンラインに見せる
    common/ApiStatus.java       /v1/status・/v1/start の応答の読み取り
    common/WaitPhase.java       起動待ちの段階の決め方（MC に依存しない。単体テストあり）
    common/ServerListCache.java 一覧の見た目を覚えるファイル
    mixin/ConnectScreenMixin.java       startConnecting の入口で接続先を記録
    mixin/DisconnectedScreenAccessor.java  接続失敗の画面の reason / parent を読む
    server/ServerConfig.java    ForgeConfigSpec (COMMON 扱いで config/homeserver-server.toml)
    server/ServerLifecycle.java サーバーのイベントを受けて報告・無人判定・停止
    server/StatusReporter.java  状態報告（専用スレッドで順に送る）
    server/IdleTracker.java     無人時間の判定（MC に依存しない。単体テストあり）
```

- クライアント専用クラスは `client/` と `mixin/` に分け、`FMLEnvironment.dist` がクライアントのときだけ `ClientSetup.init()` で読み込む。Mixin も `homeserver.mixins.json` の `client` にだけ登録する
- **jar は 1 つ**（v0.2.0〜）。サーバーと友達の両方に同じ jar を入れる。理由: 配るファイルが 1 つで済み、版のずれが起きない。どちらの働きをするかは実行環境で決まり、互いのコードは読み込まれない
- `mods.toml` の `displayTest` は `IGNORE_ALL_VERSION`。MOD を入れていないクライアントでも接続でき、サーバー一覧に不一致の印も出ない（2026-12-14 の実装で `MATCH_VERSION` から変更。クライアント側がまだなく、友人が入れていなくても遊べるように）
- 実装は [homeserver-mod/](../homeserver-mod/README.md)。サーバー側 v0.1.0（2026-12-14 導入済み）、クライアント側 v0.2.0 → v0.3.0（2026-12-14、見た目の変更）

## クライアント側

### 2026-12-14 の本人の要望（v0.2.0 を試したあと）で変えたこと（v0.3.0）
- サーバー一覧では、止まっていてもオンラインに見せる（一覧の ping で起動しない方針はそのまま）
- 接続失敗の画面は「サーバーを起動しています」という読み込み中の見た目にし、「サーバー一覧に戻る」の上に「参加する」を置く。実際に入れるようになるまでは押せない
- 下の「案内画面の文言」は v0.2.0 のもの。v0.3.0 の画面は README の「クライアント側」を参照

### サーバー一覧での見え方（v0.3.0）
- 自宅サーバーの項目を、描画直前（`ScreenEvent.Render.Pre`）に `ServerData` を書き換える。v0.3.0 は ping が `multiplayer.status.cannot_connect` で失敗してから書き換えていたが、電源が切れたホストへの ping はタイムアウト待ちで遅いため、v0.3.1 から ping 中（`ping == -2`）にも書き換える。本物の応答は `motd` を新しく作るので、こちらが入れた `motd` と同じ物かどうかで見分け、本物なら任せて覚え直す。まだ ping を始めていない項目（`pinged == false`）は触らない
- 本物の ping が通ったときの MOTD・バージョン・プロトコル・最大人数・ping 値・Forge 情報を `config/homeserver-serverlist-cache.json` に覚えておき、それを出す。人数は 0。覚えたものがなければバニラの既定（「A Minecraft Server」・0/20・30ms）
- 名前解決の失敗は書き換えない

### 起動待ちの画面（v0.3.0）
- 開いたときに `POST /v1/start`。5 秒ごとに `GET /v1/status` で段階（requested / waking / starting / running / stopping）を出す。stopped（lastError なし）に戻ったら依頼し直す（前回の停止処理中だった場合）
- 「参加する」は 5 秒ごとの本物の ping が通ったら押せるようにする。API の running は ESP32 が 25565 の開放を見た時点で立つが、Forge はワールド読み込みの前にポートを開くため、早すぎる。status ping は読み込み後にしか応答しない
- ping は描画スレッドとは別のスレッドで送る（接続待ちで止まらないように）

### 起動の合図（接続を押したら起動）
- **マルチプレイ画面には何も追加しない**（ボタンも状態表示も置かない）
- サーバー一覧の ping（一覧を開いたときの応答確認）では何もしない。勝手に起動しないため
- 流れ:
  1. プレイヤーが一覧から接続を押す。`ConnectScreen.startConnecting`（Mixin で入口にフック）に渡る `ServerAddress` のホストとポートを覚えておく。一覧の ping はここを通らない。直接接続も同じ入口を通る
  2. 接続に失敗して `DisconnectedScreen` が開いたら（`ScreenEvent.Opening`）、次の 2 つを確かめる。どちらかが違えば何もしない（元の画面のまま）
     - 失敗の理由が `disconnect.genericReason`（接続拒否・タイムアウトなど、つながらなかった）であること。サーバーに入れたうえで蹴られた場合（MOD 不一致・ホワイトリストなど）は別の理由になるので、元の理由を隠さない
     - 覚えたアドレスが設定 `serverAddresses` のどれかと一致すること（ホスト名の大文字小文字は区別しない、ポート省略は 25565）。他のサーバーには影響しない
  - ログインに成功したら覚えたアドレスは消す（ゲーム中の切断では起動依頼しない）。覚えてから 5 分を過ぎたものも使わない
  3. 一致したら `POST /v1/start {player: <自分の名前>}` を非同期で送り、画面を「起動中」の案内に差し替える
- 案内画面の文言（応答の `state` で出し分ける）:
  - `202` 受付、または `409 already_requested / already_waking / already_starting`: 「サーバーを起動中です。2 分ほどしてからもう一度参加してください」
  - `409 already_running`: 「サーバーは起動済みのはずです。少し待ってからもう一度参加してください」（MC だけ落ちている場合など）
  - `409 already_stopping`: 「サーバーは停止処理中です。停止が終わってから、もう一度参加すると起動します」
  - 起動を待つ状態（stopped / requested / waking）で `deviceOnline == false`: 「起動装置がオフラインのため、サーバーを起動できません」
  - `401`: 「合言葉が違うため起動できませんでした」
  - API に接続できない: 「起動サーバーに接続できませんでした」
  - `lastError` があれば添えて表示する（例: 「前回の起動に失敗しました（wake_timeout）」）
- 案内画面には「一覧に戻る」ボタンだけ置く（元の `DisconnectedScreen` と同じ戻り先）
- 調べた結果（2026-12-14、1.20.1 のクラスを javap で確認）: `startConnecting` は `setCurrentServer` を呼ばないので `Minecraft#getCurrentServer()` では取れない。そのため Mixin を使う。接続スレッドの失敗はすべて `DisconnectedScreen(parent, connectFailedTitle, translatable("disconnect.genericReason", ...))` になる

### HTTP
- `HttpClient.sendAsync` で送り、結果は `Minecraft.getInstance().execute(...)` でメインスレッドに戻して画面を更新する
- タイムアウト 10 秒（Cloud Run のコールドスタートを見込む）。失敗しても例外を UI スレッドに投げず、上の「接続できない」表示にする
- ポーリングはしない（起動依頼は接続失敗 1 回につき 1 回だけ）

### 設定 `config/homeserver-client.toml`
| キー | 例 | 説明 |
|---|---|---|
| `apiBaseUrl` | `https://home-server-api-xxxx.a.run.app` | Cloud Run の URL |
| `clientSecret` | `…` | 共有の合言葉（modpack 配布時に同梱） |
| `serverAddresses` | `["192.168.11.5", "<外部のアドレス>:<外部ポート>"]` | 起動依頼を送る対象の接続先（必須）。LAN 内と外部の両方の書き方を並べる。比較はホスト名とポートで行い、大文字小文字は区別しない |

## サーバー側

### 状態報告（`POST /v1/server/report`）
| タイミング | state |
|---|---|
| `ServerStartingEvent` | `starting` |
| `ServerStartedEvent` | `running`（+ players, maxPlayers） |
| プレイヤーのログイン/ログアウト、および 60 秒ごと | `running`（+ players） |
| `ServerStoppingEvent` | `stopping` |
| `ServerStoppedEvent` | `stopped` |

- 報告は専用の単一スレッド executor で非同期に送る。メインのサーバースレッドはブロックしない
- 停止時の報告は最大 3 秒だけ待ってから捨てる。シャットダウンを遅らせないため

### 無人自動停止
- 起動直後の猶予 `bootGraceMinutes`（既定 15 分）が過ぎた後、プレイヤー 0 人が `idleShutdownMinutes`（既定 90 分）続いたら停止する
- 停止手順:
  1. ログに予告を出す（残り 1 分）。ここで誰かが入ったらキャンセルする（無人なのでチャットには出さない）
  2. `autoPoweroff = true` なら、フラグファイル `auto-poweroff.flag`（サーバーのフォルダ）を作る。`/run` の下は MC のユーザーが書けないため、サーバーのフォルダに置く
  3. `server.halt(false)` で通常停止する（ワールドは保存される）
- **OS の電源断は MOD では行わない。** MC を root で動かさないため、systemd に任せる:
  `minecraft.service` に `ExecStopPost=+/usr/local/bin/mc-auto-poweroff` を足し、フラグがあれば `systemctl poweroff` する（フェーズ 7 で実装）
  - MC が自分で正常終了（終了コード 0）すると、`Restart=on-failure` なので再起動はされない
  - MC が自分で終了したときも systemd は `ExecStop` を実行する。元の `ExecStop` は止まった MC の FIFO に `stop` を書き、ソケット起動で MC が再起動していた（2026-12-14 実機）。`ExecStop=/usr/local/bin/mc-stop`（MC が動いているときだけ `stop` を送る。[server/systemd/mc-stop](../server/systemd/mc-stop)）で解消。`mc-auto-poweroff` はフラグを消してから電源を切る

### 設定 `config/homeserver-server.toml`
`apiBaseUrl` / `serverToken` / `reportIntervalSeconds` は `[api]` の下、残りは `[idleShutdown]` の下に置く（見本: [homeserver-server.example.toml](../homeserver-mod/config/homeserver-server.example.toml)）。確認用に `/homeserver status`（OP レベル 3 / コンソール）がある。

| キー | 既定 | 説明 |
|---|---|---|
| `apiBaseUrl` | | Cloud Run の URL |
| `serverToken` | | サーバー報告用トークン（クライアントには配らない） |
| `reportIntervalSeconds` | 60 | 定期報告の間隔 |
| `idleShutdownMinutes` | 90 | 無人のまま停止するまでの時間（0 で無効） |
| `bootGraceMinutes` | 15 | 起動直後に自動停止しない時間 |
| `autoPoweroff` | true | 自動停止後に OS も電源断するか |
| `poweroffFlagPath` | `auto-poweroff.flag` | systemd と共有するフラグファイル（相対パスはサーバーのフォルダから） |

## セキュリティ上の前提
- `clientSecret` は modpack に入れて配るので漏れうる。漏れても可能なのは「起動リクエスト」と「状態の閲覧」だけ。最悪のケースは勝手に起動されることだが、無人なら自動停止（90 分）で落ちる
- 漏れたら Secret Manager で値を差し替え、modpack の設定を更新する
- `serverToken` / `DEVICE_TOKEN` は自宅サーバーと ESP32 にだけ置く

## 既知の制約・検討事項
- MC だけを手動停止した場合（OS は起動したまま）: その後の起動リクエストで WoL は送られるが、MC は起動しない（`starting` → 15 分後に `start_timeout`）。対策案: ESP32 のポーリングで「host up かつ mc down かつ requested」のとき、サーバー上の小さなエージェントが `systemctl start minecraft` する。フェーズ 7 で検討する
- ビルドには Forge MDK（`maven.minecraftforge.net`）が必要。手元の PC かネットワーク許可のある環境でビルドする
