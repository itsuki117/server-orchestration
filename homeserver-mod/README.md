# homeserver-mod

Minecraft 1.20.1 / Forge 47.x 用の MOD です。設計は [docs/mod-design.md](../docs/mod-design.md) にあります。

**同じ jar をサーバーとクライアント（友達）の両方に入れます。** どちらの働きをするかは、jar が入った場所で自動的に決まります。
- サーバーに入っていれば、サーバー側の働きをします。
- 友達のPCに入っていれば、クライアント側の働きをします。
- シングルプレイでは何もしません。

## サーバー側（専用サーバー）

- **状態報告**: Cloud Run の `POST /v1/server/report` に送ります（トークンは `SERVER_TOKEN`）。
  - 起動時: `starting`、起動完了: `running`
  - プレイヤーの出入りと60秒ごと: `running` とプレイヤー一覧
  - 停止時: `stopping`、そのあと `stopped`
- **無人時の自動停止**: プレイヤー0人が90分続くとワールドを保存して MC を止めます（`/stop` と同じ）。起動から15分は止めません。
  - 止める前に、フラグファイル `auto-poweroff.flag` をサーバーのフォルダに作ります。
  - MC が終わると systemd の `mc-auto-poweroff` がこのフラグを見つけて OS の電源を切ります。
  - `/stop` や `systemctl stop minecraft` で止めたときはフラグがないので、電源は切れません。
- **確認用のコマンド**: `/homeserver status`（OP レベル3以上、またはコンソール）で、人数、停止までの残り秒数、報告と電源断の設定が出ます。
- **設定ファイル**: `config/homeserver-server.toml`（見本は [config/homeserver-server.example.toml](config/homeserver-server.example.toml)）

## クライアント側（友達のPC）

画面にボタンは足しません。動くのは、次の3つがすべてそろったときだけです。
- サーバー一覧で「サーバーに接続」を押した（または直接接続した）
  - サーバー一覧を開いたときの応答確認（ping）では何もしません。
- その接続先が、設定 `serverAddresses` のどれかと同じ
  - ほかのサーバーへの接続には何もしません。
- 接続そのものに失敗した（接続拒否・タイムアウトなど）
  - サーバーに入れたうえで切断された場合（MOD の不一致、ホワイトリストなど）は、元の画面のままです。

このとき、接続失敗の画面を「自宅サーバー」の画面に差し替えます。合言葉付きで `POST /v1/start` を送り、結果に合わせて次のように案内します。

| API の状態 | 表示 |
|---|---|
| 起動を受け付けた / 起動の途中 | サーバーを起動中です。2分ほどしてからもう一度参加してください |
| すでに動いている | サーバーは起動済みのはずです。少し待ってからもう一度参加してください… |
| 停止処理中 | サーバーは停止処理中です。1分ほどして停止が終わってから、もう一度参加すると起動します |
| ESP32 がオフライン | 起動装置がオフラインのため、サーバーを起動できません… |
| 合言葉が違う（401） | 合言葉が違うため起動できませんでした… |
| API に届かない | 起動の受付（API）に接続できませんでした… |

- 前回の起動に失敗していれば（`lastError`）、その理由も黄色で出します。
- 元の接続エラーは灰色で出します。
- 「サーバー一覧に戻る」ボタンで一覧に戻ります。
- 文言は日本語と英語です（`assets/homeserver/lang/`）。
- **設定ファイル**: `config/homeserver-client.toml`（見本は [config/homeserver-client.example.toml](config/homeserver-client.example.toml)）
  - `apiBaseUrl`: Cloud Run の URL
  - `clientSecret`: 共有の合言葉（`CLIENT_SECRET`）
  - `serverAddresses`: サーバー一覧に登録したアドレスと同じ書き方で並べます（例: LAN 内用の `192.168.11.5` と、外部用の `<アドレス>:<ポート>`）
    - ポートを省くと 25565 として扱います。
    - 大文字と小文字は区別しません。
- 接続先を知るために、Mixin を1か所だけ使っています。
  - `ConnectScreen.startConnecting` の入口で接続先を覚えます。
  - 接続失敗の画面（`DisconnectedScreen`）からは、理由と戻り先を読むだけです。
  - Mixin はクライアントでだけ働きます。

**友達がこの MOD を入れていなくても、接続はできます。** サーバー一覧に不一致の印も出ません（`displayTest="IGNORE_ALL_VERSION"`）。入れていない人は、サーバーが止まっているときに自分では起動できないだけです。

## ビルド（Windows）

JDK 17 が必要です。このPCでは、Java が持つ証明書の一覧では HTTPS の接続に失敗します（gcloud と同じ症状）。そのため、Windows の証明書ストアを使う指定を付けて実行します。

```powershell
cd "C:\Users\Itsuk\Documents\Code file\server_orchestration\homeserver-mod"
$env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-17.0.6.10-hotspot"
$env:GRADLE_OPTS = "-Djavax.net.ssl.trustStoreType=Windows-ROOT"
.\gradlew.bat build "-Dorg.gradle.jvmargs=-Xmx3G -Djavax.net.ssl.trustStoreType=Windows-ROOT"
```

- できるもの: `build/libs/homeserver-<version>.jar`（reobf 済み。そのまま `mods/` に入れられます）
- テスト: `.\gradlew.bat test`（30件）。Minecraft 本体は起動しません。
  - サーバー側: 無人判定、報告の JSON、HTTP、報告キュー
  - クライアント側: 接続先の判定、`/v1/start` の応答から表示の種類を決める処理、非同期の HTTP
- 試験用クライアント: `.\gradlew.bat runClient -PquickPlay=localhost:25599`
  - 起動するとすぐ、閉じたポートに接続して失敗し、起動依頼が送られます。
  - その前に、設定 `run/config/homeserver-client.toml` を用意し、ローカル API（`cloud-run` で `npm run dev`）を起動しておきます。

## サーバーへの入れ方

2026-12-14 に v0.1.0 を導入済みです。v0.2.0 ではクライアント側を足しただけで、サーバー側の動きは変わっていません。サーバーの jar を入れ替えるかどうかは任意です（入れ替える場合は、古い jar を消してから新しい jar を置き、MC を再起動します）。

以下は本人が行います。サーバーは 192.168.11.5、MC のフォルダは `/home/minecraft/deceasedcraft` です。

### 1. ファイルをサーバーに送る（このPCの PowerShell）

`<ユーザー名>` は SSH で使っている名前に置き換えてください。

```powershell
cd "C:\Users\Itsuk\Documents\Code file\server_orchestration"
scp homeserver-mod\build\libs\homeserver-0.2.0.jar server\systemd\mc-auto-poweroff server\systemd\mc-stop server\systemd\minecraft.service.d\auto-poweroff.conf homeserver-mod\config\homeserver-server.example.toml <ユーザー名>@192.168.11.5:/tmp/
```

### 2. 置く（サーバーの SSH）

```bash
# MOD
sudo install -o minecraft -g minecraft -m 644 /tmp/homeserver-0.2.0.jar /home/minecraft/deceasedcraft/mods/
# 電源断スクリプト（root 用）と systemd の追加設定
sudo install -o root -g root -m 755 /tmp/mc-auto-poweroff /tmp/mc-stop /usr/local/bin/
sudo sed -i 's/\r$//' /usr/local/bin/mc-auto-poweroff /usr/local/bin/mc-stop
sudo install -D -o root -g root -m 644 /tmp/auto-poweroff.conf /etc/systemd/system/minecraft.service.d/auto-poweroff.conf
sudo systemctl daemon-reload
systemctl cat minecraft | tail -8   # 末尾に ExecStartPre / ExecStopPost が足されていれば OK
```

あわせて、`/etc/systemd/system/minecraft.service` の `ExecStop=` の行を、次の1行に置き換えます（`sudo nano` で編集）。そのあと、もう一度 `sudo systemctl daemon-reload` を実行します。

```ini
ExecStop=/usr/local/bin/mc-stop
```

これが必要な理由は次のとおりです。
- 元の `ExecStop` は、MC が動いていてもいなくても FIFO に `stop` を書いていました。
- MOD が MC を自分で止めたあとでも、systemd は `ExecStop` を実行します。
- MC が止まっているときに `/run/minecraft.stdin` へ書くと、`minecraft.socket` のソケット起動で MC がまた起動してしまいます。
- `mc-stop` は、MC が動いているときだけ `stop` を送ります。

### 3. 設定ファイルを作る（サーバーの SSH）

```bash
sudo install -o minecraft -g minecraft -m 600 /tmp/homeserver-server.example.toml /home/minecraft/deceasedcraft/config/homeserver-server.toml
sudo -u minecraft nano /home/minecraft/deceasedcraft/config/homeserver-server.toml
```

次の2か所を書き換えます。トークンの値はこのファイルにだけ書いてください。

- `apiBaseUrl`: Cloud Run の URL（ESP32 の `secrets.h` に入れたものと同じ）
- `serverToken`: Secret Manager の `SERVER_TOKEN` の値。このPCの PowerShell で `gcloud secrets versions access latest --secret=SERVER_TOKEN` を実行すると表示されます

### 4. MC を再起動して確かめる

再起動すると、遊んでいる人は切断されます。誰もいないときに行ってください。

```bash
sudo systemctl restart minecraft
journalctl -u minecraft -f | grep homeserver
```

- 起動時に `[homeserver] reports=on idleShutdown=90min bootGrace=15min autoPoweroff=true flag=/home/minecraft/deceasedcraft/auto-poweroff.flag` が出れば設定は読めています（Ctrl+C で抜けます）。
- `reports=off` と出る場合: `apiBaseUrl` か `serverToken` が空です。
- `report ... failed ... HTTP 401` と出る場合: トークンが違います。
- `echo "homeserver status" | sudo tee /run/minecraft.stdin` を実行すると、journal に人数と停止までの残り秒数が出ます。
- このPCから API の状態を見て、`state` が `running` になっていることを確かめます。

  ```powershell
  $secret = gcloud secrets versions access latest --secret=CLIENT_SECRET
  Invoke-RestMethod -Uri "<Cloud Run の URL>/v1/status" -Headers @{ "x-api-key" = $secret }
  ```

### 5. 自動停止と電源断を試す（任意。サーバーの電源が切れます）

1. 設定を `idleShutdownMinutes = 2`、`bootGraceMinutes = 0` にして、`sudo systemctl restart minecraft` を実行します。
2. 誰も入らずに待ちます。約2分で journal に `[homeserver] nobody online for 2 min; stopping the server` が出て、MC が保存して終わり、サーバーの電源が切れます。
3. 次に起動したら `journalctl -u minecraft -b -1 | grep -E "homeserver|mc-auto-poweroff"` を実行します。前回の起動の記録に `mc-auto-poweroff: idle stop by the MOD ...; powering off` があることを確かめます。
4. 設定を `90` と `15` に戻して、MC を再起動します。

2026-12-14 の実機試験の結果は次のとおりです。
- 1回目は、電源が切れるまで約5分掛かりました。
  - 原因：元の `ExecStop` が、止まった MC の FIFO に `stop` を書き、ソケット起動で MC がまた起動していました（`mc-auto-poweroff` の約2分後に MC が起動）。
  - その MC は、電源断の処理の中で止まりました。
- `ExecStop=/usr/local/bin/mc-stop` に替えたあとは、MC の停止から3秒で電源が切れ、MC の再起動も起きませんでした。

**注意：** MC が止まっているときに `/run/minecraft.stdin` へ何かを書くと、MC が起動します。`homeserver status` などのコマンドは、MC が動いているときだけ送ってください。

## 元に戻す

```bash
sudo rm /home/minecraft/deceasedcraft/mods/homeserver-*.jar /etc/systemd/system/minecraft.service.d/auto-poweroff.conf
sudo systemctl daemon-reload && sudo systemctl restart minecraft
```

`ExecStop=/usr/local/bin/mc-stop` は、MOD を外してもそのままで構いません。こちらのほうが安全です。

## クライアント（友達）への入れ方

### まず自分のPCで試す（本人）

1. 自分の DeceasedCraft のインスタンス（GDLauncher）の `mods` フォルダに `homeserver-0.2.0.jar` を入れます。
   - GDLauncher でインスタンスを右クリックし、「フォルダを開く」で開けます。
   - jar はこのPCの `C:\Users\Itsuk\Documents\Code file\server_orchestration\homeserver-mod\build\libs\` にあります。
2. 同じインスタンスの `config` フォルダに `homeserver-client.toml` を作ります。
   - 中身は [config/homeserver-client.example.toml](config/homeserver-client.example.toml) を写して、次の3つを書き込みます。
     - `apiBaseUrl`
     - `clientSecret`：`gcloud secrets versions access latest --secret=CLIENT_SECRET` で取り出せます
     - `serverAddresses`：サーバー一覧に登録してあるアドレスと同じ書き方
   - 一度ゲームを起動すると、このファイルは空の値で自動的に作られます。それを書き換えても構いません。
3. 試験 1（止まっているときに起動する）
   - サーバーが止まっている状態で、ゲームのサーバー一覧から自宅サーバーに「接続」します。
   - しばらく（最大30秒ほど）すると「自宅サーバー」の画面に変わり、「サーバーを起動中です…」と出れば成功です。
   - ESP32 のログに `[wol] sent (api)` が出て、サーバーの電源が入ります。
   - 2分ほどして、もう一度接続すると入れます。
4. 試験 2（動いているときは邪魔しない）
   - サーバーが動いているときに接続して、普通に入れることを確かめます。
5. 試験 3（ほかのサーバーには何もしない）
   - 自宅サーバー以外のサーバーへの接続に失敗しても、いつもの接続失敗の画面のままであることを確かめます（任意）。
6. 試験 4（一覧の ping では起動しない）
   - サーバーが止まっている状態でサーバー一覧を開くだけでは起動しないことを確かめます。
   - ESP32 のログに何も出なければ OK です。

うまくいかないときは、インスタンスの `logs/latest.log` で `[homeserver]` を検索します。
- 次の行が出ていれば、起動依頼までは動いています。
  - `could not reach the home server; asking it to start`
  - `start request -> HTTP 202 (STARTING)`
- 何も出ないときは、`serverAddresses` がサーバー一覧のアドレスと一致していません。
- `apiBaseUrl or clientSecret is empty` と出るときは、設定ファイルが読めていません。

### 友達に配る

友達に渡すのは次の2つです。友達はそれぞれ、自分の DeceasedCraft のインスタンスに置きます。

| ファイル | 置き場所（インスタンスのフォルダ内） |
|---|---|
| `homeserver-0.2.0.jar` | `mods/` |
| 値を入れた `homeserver-client.toml` | `config/` |

- 設定ファイルには合言葉と外部アドレスが入っています。
  - 友達だけに直接渡してください（個別のメッセージなど）。
  - 公開の場所やリポジトリには置かないでください。
- 合言葉が漏れたときにできるのは「起動の依頼」と「状態の閲覧」だけです。誰もいなければ90分で止まります。
  - 漏れたと分かったら、Secret Manager の `CLIENT_SECRET` を新しい値にして Cloud Run を再デプロイし、友達の設定ファイルを配り直します。
- MOD を入れていない友達も、これまでどおり接続できます。サーバーが止まっているときに自分では起動できないだけです。
