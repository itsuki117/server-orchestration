# homeserver-mod（サーバー側）

Minecraft 1.20.1 / Forge 47.x 用の MOD。設計は [docs/mod-design.md](../docs/mod-design.md)。

今入っているのは **専用サーバー側の働きだけ** です。クライアント側（接続を押したら起動）はまだありません。

- **状態報告**: Cloud Run の `POST /v1/server/report` に送ります（トークンは `SERVER_TOKEN`）。
  - 起動時: `starting`、起動完了: `running`
  - プレイヤーの出入りと60秒ごと: `running` とプレイヤー一覧
  - 停止時: `stopping`、そのあと `stopped`
- **無人時の自動停止**: プレイヤー0人が90分続くとワールドを保存して MC を止めます（`/stop` と同じ）。起動から15分は止めません。
  - 止める前に、フラグファイル `auto-poweroff.flag` をサーバーのフォルダに作ります。
  - MC が終わると systemd の `mc-auto-poweroff` がこのフラグを見つけて OS の電源を切ります。
  - `/stop` や `systemctl stop minecraft` で止めたときはフラグがないので、電源は切れません。
- **確認用のコマンド**: `/homeserver status`（OP レベル3以上、またはコンソール）で、人数、停止までの残り秒数、報告と電源断の設定が出ます。
- **クライアントやシングルプレイでの動き**: 何もしません（設定ファイルも作りません）。
- **クライアントに入れる必要**: ありません。サーバー一覧でバージョン不一致の印も出ません（`displayTest="IGNORE_ALL_VERSION"`）。

## ビルド（Windows）

JDK 17 が必要です。このPCでは、Java が持つ証明書の一覧では HTTPS の接続に失敗します（gcloud と同じ症状）。そのため、Windows の証明書ストアを使う指定を付けて実行します。

```powershell
cd "C:\Users\Itsuk\Documents\Code file\server_orchestration\homeserver-mod"
$env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-17.0.6.10-hotspot"
$env:GRADLE_OPTS = "-Djavax.net.ssl.trustStoreType=Windows-ROOT"
.\gradlew.bat build "-Dorg.gradle.jvmargs=-Xmx3G -Djavax.net.ssl.trustStoreType=Windows-ROOT"
```

- できるもの: `build/libs/homeserver-<version>.jar`（reobf 済み。そのまま `mods/` に入れられます）
- テスト: `.\gradlew.bat test`（無人判定、報告の JSON、HTTP、報告キューを試します。Minecraft 本体は起動しません）

## サーバーへの入れ方

以下は本人が行います。サーバーは 192.168.11.5、MC のフォルダは `/home/minecraft/deceasedcraft` です。

### 1. ファイルをサーバーに送る（このPCの PowerShell）

`<ユーザー名>` は SSH で使っている名前に置き換えてください。

```powershell
cd "C:\Users\Itsuk\Documents\Code file\server_orchestration"
scp homeserver-mod\build\libs\homeserver-0.1.0.jar server\systemd\mc-auto-poweroff server\systemd\mc-stop server\systemd\minecraft.service.d\auto-poweroff.conf homeserver-mod\config\homeserver-server.example.toml <ユーザー名>@192.168.11.5:/tmp/
```

### 2. 置く（サーバーの SSH）

```bash
# MOD
sudo install -o minecraft -g minecraft -m 644 /tmp/homeserver-0.1.0.jar /home/minecraft/deceasedcraft/mods/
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
sudo rm /home/minecraft/deceasedcraft/mods/homeserver-0.1.0.jar /etc/systemd/system/minecraft.service.d/auto-poweroff.conf
sudo systemctl daemon-reload && sudo systemctl restart minecraft
```

`ExecStop=/usr/local/bin/mc-stop` は、MOD を外してもそのままで構いません。こちらのほうが安全です。
