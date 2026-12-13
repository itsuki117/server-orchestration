# Cloud Run API

Forge MOD（クライアント / サーバー）と ESP32 の間で、自宅サーバーの状態を Firestore 経由で受け渡す API。

## ローカル実行・テスト

```bash
npm install
npm test          # 状態遷移・HTTP・Firestore ラッパーのテスト
npm run dev       # メモリストアで :8080 起動（合言葉は dev-client / dev-device / dev-server）。Windows でも可
npm run client -- status                  # 状態取得（クライアント MOD の代わり）
npm run client -- start Steve             # 起動要求
npm run client -- report running Steve    # サーバー MOD の代わりに状態報告
```
ESP32 をローカル API に向けて試験する手順は [docs/esp32-agent.md](../docs/esp32-agent.md)。

## 認証

| トークン | 持つ人 | 送り方 | 使えるエンドポイント |
|---|---|---|---|
| `CLIENT_SECRET` | 全プレイヤー（クライアント MOD の設定に書く共有の合言葉） | `X-Api-Key: …` または `Authorization: Bearer …` | `/v1/status`, `/v1/start` |
| `SERVER_TOKEN` | 自宅サーバーの MOD のみ | 同上 | `/v1/server/report` |
| `DEVICE_TOKEN` | ESP32 のみ | 同上 | `/v1/device/poll` |

クライアントの合言葉はプレイヤーに配布するため漏れうる前提で、できることを「起動リクエストと状態取得」だけに絞っています。漏れて困るのは「勝手に起動される」ことだけです。状態を偽装できないよう、サーバー報告用のトークンは別にしています。

## エンドポイント

### `GET /v1/status`（クライアント）
```json
{ "state": "running", "stateChangedAt": "2026-12-13T06:50:03.650Z", "requestedBy": "Steve",
  "players": ["Steve"], "playerCount": 1, "maxPlayers": 10, "lastError": null, "deviceOnline": true }
```
`lastError`: `device_unreachable`（ESP32 が来ない）/ `wake_timeout`（WoL 後に起動しない）/ `start_timeout`（MC が起動しない）

### `POST /v1/start`（クライアント）
body: `{ "player": "Steve" }` → `202`（受付）/ `409`（すでに起動中など。`reason: already_<state>`）。本文は status と同じ形式。

### `GET /v1/device/poll?host=up|down&mc=up|down`（ESP32、10 秒間隔想定）
- `host`: サーバー OS が起動しているか（TCP 22 で判定）
- `mc`: Minecraft が接続を受け付けるか（TCP 25565 で判定）

→ `{ "command": "wake" | "none", "state": "waking" }`。`wake` のときは WoL を送信する。

### `POST /v1/server/report`（サーバー MOD）
body: `{ "state": "starting|running|stopping|stopped", "players": ["Steve"], "maxPlayers": 10 }`

## 状態遷移

```
stopped --start--> requested --poll(wake)--> waking --host up--> starting --report running / mc up--> running
   ^                   |                        |                    |                                  |
   |  2分 ESP32 来ない --+      10分起動しない ----+     15分 MC 起動せず --+            report stopping        v
   +-------------------------------------- host down 90秒 / report stopped ---------------------- stopping
```
- waking 中は 30 秒ごとに WoL を再送
- ESP32 は 25565 の疎通を報告するので、サーバー MOD からの報告がなくても `running` に遷移します。手動起動したサーバーにも追従します
- Firestore の無料枠（書き込み 2 万回/日）に収まるよう、変化のないポーリングは 60 秒に 1 回だけ保存します（約 1,500 回/日）

## デプロイ

2026-12-13 に本人の手で実施済み（プロジェクト `home-server-517607`、サービス `home-server-api`）。手順は以下。

GCP プロジェクトでは課金を有効にしておく必要があります。リージョンは `asia-northeast1` を想定しています。

```bash
PROJECT_ID=your-project
REGION=asia-northeast1
gcloud config set project $PROJECT_ID

# 1. API 有効化
gcloud services enable run.googleapis.com firestore.googleapis.com \
  secretmanager.googleapis.com cloudbuild.googleapis.com artifactregistry.googleapis.com

# 2. Firestore（Native モード）
gcloud firestore databases create --location=$REGION

# 3. シークレット（値はランダム生成。CLIENT_SECRET は MOD 設定に書くので控えておく）
for name in CLIENT_SECRET SERVER_TOKEN DEVICE_TOKEN; do
  openssl rand -base64 24 | tr -d '\n' | gcloud secrets create $name --data-file=-
done

# 4. 実行用サービスアカウント（Firestore 読み書き + シークレット読み取りのみ）
gcloud iam service-accounts create home-server-api
SA=home-server-api@$PROJECT_ID.iam.gserviceaccount.com
gcloud projects add-iam-policy-binding $PROJECT_ID --member=serviceAccount:$SA --role=roles/datastore.user
for name in CLIENT_SECRET SERVER_TOKEN DEVICE_TOKEN; do
  gcloud secrets add-iam-policy-binding $name --member=serviceAccount:$SA --role=roles/secretmanager.secretAccessor
done

# 5. デプロイ（ソースから Cloud Build でビルド）
gcloud run deploy home-server-api --source . --region $REGION \
  --service-account $SA --allow-unauthenticated \
  --min-instances 0 --max-instances 1 --cpu 1 --memory 256Mi \
  --set-secrets CLIENT_SECRET=CLIENT_SECRET:latest,SERVER_TOKEN=SERVER_TOKEN:latest,DEVICE_TOKEN=DEVICE_TOKEN:latest
```

- `--allow-unauthenticated`: 認証は IAM ではなくアプリ側のトークンで行う（MOD や ESP32 に Google の認証を持たせない）
- `--max-instances 1`: 状態は Firestore のトランザクションで守っているので複数でも壊れないが、コストの上限として 1 に固定
- Firestore のセキュリティルールは初期状態（クライアント SDK からは全拒否）のままで良い。サーバー SDK は IAM で通る
- コスト目安: 10 秒間隔のポーリングでも Cloud Run・Firestore ともに無料枠内に収まる見込み

### トラブルシュート
- **`--source` デプロイのビルドが `storage.objects.get` の権限不足（PERMISSION_DENIED）で失敗する**
  新しいプロジェクトでは、Cloud Build が Compute Engine のデフォルトサービスアカウントで動き、ソースの読み取り権限がないことがある。`roles/run.builder` を付けてから再デプロイする（2026-12-13 の初回デプロイで発生し、これで解消）:
  ```bash
  PROJECT_NUMBER=$(gcloud projects describe $PROJECT_ID --format='value(projectNumber)')
  gcloud projects add-iam-policy-binding $PROJECT_ID \
    --member=serviceAccount:$PROJECT_NUMBER-compute@developer.gserviceaccount.com --role=roles/run.builder
  ```
