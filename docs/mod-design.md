# Forge MOD 設計

対象: **Minecraft 1.20.1 / Forge 47.x（DeceasedCraft 5.10.16）**
配布: 1 つの jar を **クライアントとサーバーの両方** に入れる（modpack の `mods/` に追加）。

API の仕様は [cloud-run/README.md](../cloud-run/README.md) を参照。

## 構成

```
homeserver-mod/
  src/main/java/<pkg>/
    HomeServerMod.java          @Mod エントリ。設定登録
    common/ApiClient.java       java.net.http.HttpClient による非同期 HTTP（両サイド共通）
    common/Json.java            Gson（MC 同梱）で入出力
    client/ClientConfig.java    ForgeConfigSpec (CLIENT)
    client/MultiplayerScreenHook.java   ScreenEvent.Init.Post でボタン追加
    client/StatusPoller.java    画面表示中だけ /v1/status をポーリング
    server/ServerConfig.java    ForgeConfigSpec (SERVER → config/ に置く COMMON 扱い)
    server/StatusReporter.java  状態報告
    server/IdleShutdown.java    無人自動停止
```

- クライアント専用クラスは `@Mod.EventBusSubscriber(value = Dist.CLIENT)` に分離し、専用サーバーで読み込まれないようにする
- `mods.toml` の `displayTest` は `MATCH_VERSION`（両方に入れる前提）

## クライアント側

### UI
- **マルチプレイ画面**（`JoinMultiplayerScreen`）の下部に次の 2 つを追加する
  - ボタン「自宅サーバーを起動」
  - 状態ラベル（例: `停止中` / `起動リクエスト受付` / `電源 ON 中…` / `MC 起動中… (3:12)` / `稼働中 2/10人` / `停止処理中`）
- ボタンは `state == stopped` のときだけ有効にする。押すと `POST /v1/start {player: <自分の名前>}` を送る
- ESP32 がオフライン（`deviceOnline == false`）なら「起動装置オフライン」と表示し、ボタンは無効にする
- `lastError` があれば赤字で表示する（例: 「起動に失敗しました（wake_timeout）」）
- (任意) 接続失敗画面（`DisconnectedScreen`）にも同じボタンを出す。対象アドレスが設定と一致する場合のみ

### ポーリング
- マルチプレイ画面を開いている間だけ 5 秒間隔で `/v1/status` を取得する。画面を閉じたら止める
- HTTP は `HttpClient.sendAsync` で行い、結果は `Minecraft.getInstance().execute(...)` でメインスレッドに戻して UI を更新する
- タイムアウト 5 秒。失敗しても例外を UI スレッドに投げず、「API に接続できません」と表示する

### 設定 `config/homeserver-client.toml`
| キー | 例 | 説明 |
|---|---|---|
| `apiBaseUrl` | `https://home-server-api-xxxx.a.run.app` | Cloud Run の URL |
| `clientSecret` | `…` | 共有の合言葉（modpack 配布時に同梱） |
| `serverAddress` | `example.ddns.net` | 接続失敗画面でボタンを出す対象アドレス（任意） |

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
- 起動直後の猶予 `bootGraceMinutes`（既定 15 分）が過ぎた後、プレイヤー 0 人が `idleShutdownMinutes`（既定 15 分）続いたら停止する
- 停止手順:
  1. チャットとログに予告を出す（残り 1 分）。ここで誰かが入ったらキャンセルする
  2. `autoPoweroff = true` なら、フラグファイル `/run/minecraft/auto-poweroff` を作る
  3. `server.halt(false)` で通常停止する（ワールドは保存される）
- **OS の電源断は MOD では行わない。** MC を root で動かさないため、systemd に任せる:
  `ExecStopPost=+/usr/local/bin/mc-auto-poweroff` がフラグを確認し、あれば `systemctl poweroff` する（フェーズ 7 で実装）

### 設定 `config/homeserver-server.toml`
| キー | 既定 | 説明 |
|---|---|---|
| `apiBaseUrl` | | Cloud Run の URL |
| `serverToken` | | サーバー報告用トークン（クライアントには配らない） |
| `reportIntervalSeconds` | 60 | 定期報告の間隔 |
| `idleShutdownMinutes` | 15 | 無人のまま停止するまでの時間（0 で無効） |
| `bootGraceMinutes` | 15 | 起動直後に自動停止しない時間 |
| `autoPoweroff` | true | 自動停止後に OS も電源断するか |
| `poweroffFlagPath` | `/run/minecraft/auto-poweroff` | systemd と共有するフラグファイル |

## セキュリティ上の前提
- `clientSecret` は modpack に入れて配るので漏れうる。漏れても可能なのは「起動リクエスト」と「状態の閲覧」だけ。最悪のケースは勝手に起動されることだが、無人なら自動停止で落ちる
- 漏れたら Secret Manager で値を差し替え、modpack の設定を更新する
- `serverToken` / `DEVICE_TOKEN` は自宅サーバーと ESP32 にだけ置く

## 既知の制約・検討事項
- MC だけを手動停止した場合（OS は起動したまま）: その後の起動リクエストで WoL は送られるが、MC は起動しない（`starting` → 15 分後に `start_timeout`）。対策案: ESP32 のポーリングで「host up かつ mc down かつ requested」のとき、サーバー上の小さなエージェントが `systemctl start minecraft` する。フェーズ 7 で検討する
- ビルドには Forge MDK（`maven.minecraftforge.net`）が必要。手元の PC かネットワーク許可のある環境でビルドする
