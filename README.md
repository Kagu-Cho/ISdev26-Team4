# ISdev26-Team4

大学すごろくアプリケーションです。セットアップ、テスト、起動、デモログインの手順はこのREADMEを参照してください。参加者・開始権限者向けの操作説明は[ユーザーマニュアル](docs/user-manual.md)にあります。

## 必要な環境

- JDK 25
- Git
- Gradle Wrapperを実行できるシェル（Gradle本体の個別インストールは不要）

PortableGit Bashでは開発環境がJDK等のPATHを設定します。WindowsのPowerShellまたはコマンドプロンプトから実行する場合は、以下の`gradlew.bat`コマンドを使ってください。

## セットアップ

1. リポジトリをcloneし、リポジトリのルートへ移動します。
2. アプリケーションのディレクトリ`isdev26team4`へ移動します。
3. JDK 25が利用できることを確認します。Gradle Wrapperが必要なGradleを取得してビルドします。
4. DBサーバーの別途インストールや手動のDB作成は不要です。アプリは組み込みH2を使い、起動時に`src/main/resources/schema.sql`からテーブルを準備します。標準設定ではインメモリH2を使用するため、アプリを再起動するとルームと試合のデータは消えます。デモ中は再起動後に参加・開始からやり直してください。

## テスト

アプリケーションのディレクトリ`isdev26team4`で実行します。

PortableGit Bash:

```bash
./gradlew test
```

Windows PowerShellまたはコマンドプロンプト:

```powershell
gradlew.bat test
```

## 共有サーバーでの起動とログイン

アプリケーションのディレクトリ`isdev26team4`で、Profileを指定せずに起動します。標準ポートは80です。

PortableGit Bash:

```bash
./gradlew bootRun
```

Windows PowerShellまたはコマンドプロンプト:

```powershell
gradlew.bat bootRun
```

共有サーバーでは<http://150.89.233.204/Enter/1>を開き、ユーザー名`A`、`B`、`C`、`D`のいずれかでログインしてください。パスワードはリポジトリに記載せず、チーム内で共有します。

共有サーバーでは、通常は次の「共有サーバーへの自動配置」の常駐サービスでアプリが動いています。手動で`bootRun`するとポート80が重なるため、先に`systemctl --user stop isdev26team4.service`で止めてください。

共有サーバーでも標準設定のインメモリH2を使用するため、アプリの再起動や共有サーバーの再起動後はルームと試合のデータが消えます。プレイ中に自動配置を実行しないよう、発表・デモ中はデプロイタイマーを停止してください。

## 共有サーバーへの自動配置

共有サーバー（`150.89.233.204`、ユーザー `isdev26`）は、2分ごとに GitHub の `main` を確認し（ポーリング）、新しいコミットがあれば自動で取得・ビルド・再起動します。アプリは systemd のユーザーサービスとして動くので、SSH を切断しても止まりません。sudo は使いません。

### 仕組み

| ファイル | 役割 |
| --- | --- |
| `deploy/poll-and-deploy.sh` | `git fetch` → 配置済みコミットとの比較 → 作業ツリーの確認 → `git merge --ff-only` → `./gradlew clean bootJar` → jar の入れ替え → 再起動 → 起動確認。起動確認では、再起動後のサービスのプロセスがポート80で待ち受けていて、`http://localhost/Enter/1` でログイン画面が表示されることを確かめる。60秒以内に通らなければ前の版の jar に戻す |
| `deploy/isdev26team4.service` | アプリ本体。`~/.local/state/isdev26team4/current.jar` を Profile なし・ポート80で起動する |
| `deploy/isdev26team4-deploy.service` | `poll-and-deploy.sh` を1回実行する |
| `deploy/isdev26team4-deploy.timer` | 上のサービスを2分ごとに実行する |

サーバー上だけに置くもの（Git 管理しない）は `~/.local/state/isdev26team4/` にあります。

| ファイル | 内容 |
| --- | --- |
| `deploy.log` | 配置ログ（開始・成功・ビルド失敗・起動確認失敗・スキップの理由） |
| `deployed-commit` | 起動確認に通って、いま動いている版のコミット ID |
| `current.jar` / `current-commit` | いまの版の jar と、それを作ったコミット ID |
| `previous.jar` / `previous-commit` | 1つ前の（起動確認に通った）版の jar と、そのコミット ID |
| `failed-commit` | 配置に失敗したコミット ID・試した回数・時刻・種類。ビルド失敗（`build`）は30分おきに最大3回まで試し直す（依存ライブラリの取得失敗など一時的な原因に備えるため）。起動確認の失敗（`startup`）と手動ロールバック（`manual`）は試し直さず、新しいコミットを待つ |
| `build.log` | 直近の `clean bootJar` の出力 |

次の場合は配置せず、理由を `deploy.log` に書きます。サーバー上の変更は消しません。

- 作業ツリーにコミットしていない変更がある
- `main` 以外のブランチをチェックアウトしている
- `origin/main` へ fast-forward できない（サーバーで独自にコミットした など）

### 初回の設定

SSH でサーバーに接続し、次を実行します。

```bash
cd ~/ISdev26-Team4
git switch main && git pull --ff-only

# ユニットファイルを配置する
mkdir -p ~/.config/systemd/user
cp deploy/isdev26team4.service deploy/isdev26team4-deploy.service deploy/isdev26team4-deploy.timer ~/.config/systemd/user/
systemctl --user daemon-reload

# アプリをログイン時・再起動時に自動起動する（Linger は有効化済み）
systemctl --user enable isdev26team4.service

# 1回目の配置を手動で行う（ビルドして起動する。数分かかる）
bash deploy/poll-and-deploy.sh

# 2分ごとのポーリングを開始する
systemctl --user enable --now isdev26team4-deploy.timer
```

ブラウザで `http://150.89.233.204/Enter/1` を開き、ログイン画面が出れば完了です。このあと SSH を切断しても動き続けます。

`deploy/` のユニットファイルを変更する PR がマージされたときは、上の `cp` と `systemctl --user daemon-reload` をもう一度実行してください。`deploy/poll-and-deploy.sh` の変更は自動で反映されますが、その変更を取り込んだ回はまだ前の版のスクリプトで動き、次のポーリングから新しい版で動きます。

### 状態とログの確認

```bash
systemctl --user status isdev26team4.service       # アプリが動いているか
systemctl --user list-timers isdev26team4-deploy.timer  # 次のポーリング時刻
tail -n 30 ~/.local/state/isdev26team4/deploy.log   # 配置ログ
cat ~/.local/state/isdev26team4/deployed-commit     # 配置済みコミット
journalctl --user -u isdev26team4.service -n 100    # アプリのログ
journalctl --user -u isdev26team4-deploy.service -n 50  # ポーリングの実行結果
bash deploy/poll-and-deploy.sh --dry-run            # git fetch だけ行い、次に配置されるかを表示する（merge・ビルド・再起動はしない）
```

### 自動配置の停止と再開

再起動すると、インメモリ H2 の試合・ルームのデータは消えます。発表やプレイの途中でマージされると進行中の試合が失われるので、その間は自動配置を止めてください。

`stop` だけではサーバーが再起動したときにタイマーが復活するので、`disable --now` で止めます。

```bash
systemctl --user disable --now isdev26team4-deploy.timer  # 自動配置だけ止める（アプリは動き続ける。サーバーが再起動しても復活しない）
systemctl --user enable --now isdev26team4-deploy.timer   # 再開する（止めている間のマージは次のポーリングで配置される）
systemctl --user stop isdev26team4.service         # アプリも止める
systemctl --user start isdev26team4.service        # アプリを起動する（current.jar の版）
```

### うまくいかないとき

- **ビルドに失敗したコミットをもう一度試したい**: 原因を直したコミットが `main` にマージされれば自動で試します。ビルド失敗は30分おきに最大3回まで自動で試し直します。すぐに試し直す場合は `bash deploy/poll-and-deploy.sh --force` を実行します。
- **「コミットしていない変更があります」でスキップされる**: `git status` で内容を確認し、不要なら `git restore .` などで戻します（自動では消しません）。
- **手動で前の版に戻したい**: `bash deploy/poll-and-deploy.sh --rollback` を実行します。jar・`deployed-commit` などの記録をまとめて戻し、戻した版は新しいコミットがマージされるか `--force` を実行するまで自動では配置し直しません。`current.jar` を手で置き換えると記録とずれるので、手で置き換えないでください。

### リスク

- **JDK を更新すると、ポート80を使えなくなります。** ポート80は、`/usr/lib/jvm/java-25-amazon-corretto/bin/java` に付与した `cap_net_bind_service` によって sudo なしで使っています。JDK のパッケージを更新するとこの付与が外れ、アプリが起動しなくなります（`journalctl` に `Permission denied` が出る）。`getcap /usr/lib/jvm/java-25-amazon-corretto/bin/java` で確認し、外れていたらサーバー管理者に `sudo setcap cap_net_bind_service=ep <java のパス>` を依頼してください。JDK のパスが変わった場合は、2つの `.service` のパスも直します。
- 再起動すると、インメモリ H2 のデータ（試合・ルーム）は消えます（上の「停止と再開」を参照）。
- 起動確認に失敗して前の版に戻ったときも、再起動が2回起きるので、データは消えます。

## ローカルデモの起動

ローカル確認では`local-demo`プロファイルを有効にします。デモ用ユーザーとログイン方法は[ローカルデモ用ログイン手順](docs/local-demo-login.md)を参照してください。デモ用認証情報を本番環境で使用しないでください。

通常の設定ポートは80です。ポート80が使えない場合は、以下のように8080を指定します。

PortableGit Bash:

```bash
./gradlew bootRun --args='--spring.profiles.active=local-demo --server.port=8080'
```

Windows PowerShellまたはコマンドプロンプト:

```powershell
gradlew.bat bootRun --args="--spring.profiles.active=local-demo --server.port=8080"
```

起動後、ブラウザーで<http://localhost:8080/Enter/1>を開きます。ポート80を使う場合は<http://localhost/Enter/1>です。アプリを終了するには起動したターミナルで`Ctrl+C`を押します。

## ドキュメント

- [ユーザーマニュアル](docs/user-manual.md)
- [ローカルデモ用ログイン手順](docs/local-demo-login.md)
- [ゲームルール共有仕様](docs/game-rules.md)
- [ゲームAPI共有仕様](docs/game-api.md)
