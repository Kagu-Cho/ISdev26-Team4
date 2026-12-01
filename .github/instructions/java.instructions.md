---
applyTo: "**/src/main/java/**/*.java"
---

# Java / Spring Boot

- `docs/project.md` の `PROJECT-CONFIG` にある `app_dir` のアプリコードと書式に従う。
- `docs/ref/springboot_samples` は授業配布の参考資料（現行の `build.gradle` は Spring Boot 4.0.7 / Java 25 だが、Readme 等に旧世代の Spring Boot 2.5 / Java 11 由来・前提の説明が残る資料）のため、既存の実装だけでは判断しにくい場合のみ必要最小限で参考にし、本アプリの Spring Boot 4 / Java 25 の構成を優先する。
- Controller はHTTP入出力、Service はユースケース、Mapper/Repository は永続化を担当する。
- 入力値、認可、例外時の振る舞いをIssueのACとテストで確認する。
- 自明なコメントは追加せず、コードだけでは分からない意図を日本語で記録する。
