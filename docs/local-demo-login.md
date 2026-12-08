# ローカルデモ用ログイン

この機能は `local-demo` Spring Profile を有効にしたローカル起動でのみ使えます。デモ用認証情報を実データや本番環境で使用しないでください。

## 起動方法

`isdev26team4` ディレクトリで実行します。

PortableGit Bash:

```bash
./gradlew bootRun --args='--spring.profiles.active=local-demo'
```

Windows コマンドプロンプトまたは PowerShell:

```powershell
gradlew.bat bootRun --args="--spring.profiles.active=local-demo"
```

標準設定のポートは `80` です。起動後、ブラウザーで `http://localhost/Enter/1` を開くとログイン画面が表示されます。

ポート `80` が使用できない場合は、起動コマンドに `--server.port=8080` を追加してください。

PortableGit Bash:

```bash
./gradlew bootRun --args='--spring.profiles.active=local-demo --server.port=8080'
```

Windows コマンドプロンプトまたは PowerShell:

```powershell
gradlew.bat bootRun --args="--spring.profiles.active=local-demo --server.port=8080"
```

この場合は `http://localhost:8080/Enter/1` を開きます。

## デモ用アカウント

| 用途 | ユーザー名 | パスワード |
| --- | --- | --- |
| 先に参加するユーザー | `demo-owner` | `owner-demo-2026` |
| もう一方の参加者 | `demo-player` | `player-demo-2026` |

## 2人で画面を確認する手順

1. 通常のブラウザープロファイルでログインし、`demo-owner` で `/Enter/1` に参加します。
2. 別のブラウザープロファイル（またはプライベートウィンドウ）で `/Enter/1` を開き、`demo-player` でログインして参加します。
3. `demo-player` 側でルーム画面を再表示すると、参加人数が2人で「ゲーム開始」ボタンが表示されないことを確認できます。
4. `demo-owner` 側でルーム画面を再表示すると、「ゲーム開始」ボタンが表示されることを確認できます。

参加者のログイン状態を独立して確認するため、2人は必ず別々のブラウザープロファイルでログインしてください。`demo-owner` が先に参加することで、ルーム作成者向けの開始ボタンを確認できます。
