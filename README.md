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
4. DBサーバーの別途インストールや手動のDB作成は不要です。アプリは組み込みH2を使い、起動時に`src/main/resources/schema.sql`からテーブルを準備します。現在の設定はインメモリDBのため、アプリを終了するとDBの状態は保持されません。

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
