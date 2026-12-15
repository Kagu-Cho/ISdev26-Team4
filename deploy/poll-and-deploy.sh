#!/usr/bin/env bash
# 共有サーバー用の自動配置スクリプト（Issue #52）
#
# origin/<DEPLOY_BRANCH> を確認し、配置済みコミットと違えば
#   fast-forward → bootJar → jar の入れ替え → 再起動 → 起動確認
# を行う。起動確認に失敗したら前の版の jar に戻す。
# isdev26team4-deploy.timer から2分ごとに実行される想定。
#
# 使い方:
#   bash deploy/poll-and-deploy.sh            通常の実行
#   bash deploy/poll-and-deploy.sh --dry-run  判定結果だけを表示する（merge・ビルド・再起動をしない）
#   bash deploy/poll-and-deploy.sh --force    配置済み・失敗済みのコミットでも配置し直す
#
# 環境変数（すべて省略可）:
#   REPO_DIR       リポジトリの場所（既定: このスクリプトの1つ上のフォルダ）
#   STATE_DIR      配置の記録・ログ・jar の置き場所（既定: ~/.local/state/isdev26team4）
#   DEPLOY_BRANCH  追従するブランチ（既定: main。検証用ブランチで試すときだけ変える）
#   APP_SERVICE    再起動する systemd ユーザーサービス（既定: isdev26team4.service）
#   HEALTH_URL     起動確認に使う URL（既定: http://localhost/Enter/1）
#   HEALTH_TIMEOUT 起動確認を待つ秒数（既定: 60）
#
# スクリプト自体も git merge で書き換わるため、処理はすべて main 関数に入れ、
# 最後の行で呼び出す（bash が関数全体を読み込んでから実行するようにする）。

set -euo pipefail

main() {
  local script_dir
  script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

  REPO_DIR="${REPO_DIR:-$(cd "$script_dir/.." && pwd)}"
  STATE_DIR="${STATE_DIR:-$HOME/.local/state/isdev26team4}"
  DEPLOY_BRANCH="${DEPLOY_BRANCH:-main}"
  APP_SERVICE="${APP_SERVICE:-isdev26team4.service}"
  HEALTH_URL="${HEALTH_URL:-http://localhost/Enter/1}"
  HEALTH_TIMEOUT="${HEALTH_TIMEOUT:-60}"

  APP_DIR="$REPO_DIR/isdev26team4"
  DEPLOYED_FILE="$STATE_DIR/deployed-commit"
  FAILED_FILE="$STATE_DIR/failed-commit"
  LAST_SKIP_FILE="$STATE_DIR/last-skip"
  LOG_FILE="$STATE_DIR/deploy.log"
  BUILD_LOG="$STATE_DIR/build.log"
  CURRENT_JAR="$STATE_DIR/current.jar"
  PREVIOUS_JAR="$STATE_DIR/previous.jar"

  DRY_RUN=false
  FORCE=false
  local arg
  for arg in "$@"; do
    case "$arg" in
      --dry-run) DRY_RUN=true ;;
      --force) FORCE=true ;;
      -h|--help) sed -n '2,23p' "${BASH_SOURCE[0]}"; return 0 ;;
      *) echo "不明なオプション: $arg" >&2; return 2 ;;
    esac
  done

  mkdir -p "$STATE_DIR"

  # 二重実行防止（タイマーと手動実行が重なっても1つだけ動く）
  if ! command -v flock >/dev/null; then
    echo "flock コマンドが見つかりません（util-linux が必要です）。" >&2
    return 1
  fi
  exec 9>"$STATE_DIR/lock"
  if ! flock -n 9; then
    echo "別の配置処理が実行中のため終了します。"
    return 0
  fi

  if ! git -C "$REPO_DIR" fetch --quiet origin "$DEPLOY_BRANCH" 2>"$STATE_DIR/fetch.err"; then
    skip "git fetch に失敗しました: $(tr '\n' ' ' <"$STATE_DIR/fetch.err")"
    return 1
  fi

  local target deployed failed
  target="$(git -C "$REPO_DIR" rev-parse "origin/$DEPLOY_BRANCH")"
  deployed="$(read_state "$DEPLOYED_FILE")"
  failed="$(read_state "$FAILED_FILE")"

  # AC2: 変化がなければ何もしない
  if [[ "$target" == "$deployed" && "$FORCE" == false ]]; then
    echo "変化なし: origin/$DEPLOY_BRANCH は配置済みコミット $(short "$target") と同じです。"
    return 0
  fi

  # AC3: 失敗したコミットを2分ごとに再ビルドしない
  if [[ "$target" == "$failed" && "$FORCE" == false ]]; then
    echo "スキップ: $(short "$target") は前回の配置に失敗したコミットです（新しいコミットを待ちます）。"
    return 0
  fi

  # AC6: サーバー上の手作業の変更を上書きしない
  local branch
  branch="$(git -C "$REPO_DIR" symbolic-ref --quiet --short HEAD || echo '(detached)')"
  if [[ "$branch" != "$DEPLOY_BRANCH" ]]; then
    skip "作業ツリーのブランチが $branch です（$DEPLOY_BRANCH ではありません）。配置を中止しました。"
    return 0
  fi
  if [[ -n "$(git -C "$REPO_DIR" status --porcelain)" ]]; then
    skip "作業ツリーにコミットしていない変更があります。配置を中止しました（git status で確認してください）。"
    return 0
  fi
  if ! git -C "$REPO_DIR" merge-base --is-ancestor HEAD "$target"; then
    skip "HEAD $(short "$(git -C "$REPO_DIR" rev-parse HEAD)") から origin/$DEPLOY_BRANCH $(short "$target") へ fast-forward できません。配置を中止しました。"
    return 0
  fi

  if [[ "$DRY_RUN" == true ]]; then
    echo "[dry-run] 配置対象: $(short "${deployed:-なし}") → $(short "$target")"
    echo "[dry-run] git merge --ff-only・bootJar・再起動を行う判定です（実際には実行しません）。"
    return 0
  fi

  rm -f "$LAST_SKIP_FILE"
  log "配置開始: $(short "${deployed:-なし}") → $(short "$target")"

  git -C "$REPO_DIR" merge --ff-only --quiet "$target"

  # AC3: ビルドに失敗したら、動いているアプリには触らない
  if ! (cd "$APP_DIR" && bash ./gradlew bootJar --no-daemon --quiet) >"$BUILD_LOG" 2>&1; then
    echo "$target" >"$FAILED_FILE"
    log "ビルド失敗: $(short "$target")。前の版のまま動かします。理由（build.log の末尾）:"
    tail -n 20 "$BUILD_LOG" | sed 's/^/    /' | tee -a "$LOG_FILE"
    return 1
  fi

  local new_jar
  new_jar="$(find "$APP_DIR/build/libs" -maxdepth 1 -name '*.jar' ! -name '*-plain.jar' | head -n 1)"
  if [[ -z "$new_jar" ]]; then
    echo "$target" >"$FAILED_FILE"
    log "ビルド失敗: $(short "$target")。build/libs に実行用の jar が見つかりません。"
    return 1
  fi

  # 前の版を退避してから入れ替える
  if [[ -f "$CURRENT_JAR" ]]; then
    cp -p "$CURRENT_JAR" "$PREVIOUS_JAR"
  fi
  cp "$new_jar" "$CURRENT_JAR.new"
  mv -f "$CURRENT_JAR.new" "$CURRENT_JAR"

  systemctl --user restart "$APP_SERVICE"
  if wait_healthy; then
    echo "$target" >"$DEPLOYED_FILE"
    rm -f "$FAILED_FILE"
    log "配置成功: $(short "$target") で起動しました（$HEALTH_URL が応答）。"
    return 0
  fi

  # AC4: 起動確認に失敗したら前の版に戻す
  echo "$target" >"$FAILED_FILE"
  if [[ ! -f "$PREVIOUS_JAR" ]]; then
    log "起動確認失敗: $(short "$target") が ${HEALTH_TIMEOUT} 秒以内に応答しません。前の版の jar がないため戻せません。"
    return 1
  fi
  log "起動確認失敗: $(short "$target") が ${HEALTH_TIMEOUT} 秒以内に応答しません。前の版 $(short "${deployed:-不明}") に戻します。"
  cp -p "$PREVIOUS_JAR" "$CURRENT_JAR"
  systemctl --user restart "$APP_SERVICE"
  if wait_healthy; then
    log "前の版 $(short "${deployed:-不明}") で起動し直しました。"
  else
    log "前の版でも起動確認に失敗しました。journalctl --user -u $APP_SERVICE を確認してください。"
  fi
  return 1
}

# 配置ログに時刻付きで1行書き、標準出力（journal）にも出す
log() {
  printf '%s %s\n' "$(date '+%Y-%m-%dT%H:%M:%S%z')" "$*" | tee -a "$LOG_FILE"
}

# 配置しない理由を記録する。同じ理由が続くときは配置ログに書かない（2分ごとに同じ行が増えないようにする）
skip() {
  local message="$1"
  echo "スキップ: $message"
  if [[ "$DRY_RUN" == true ]]; then
    return 0
  fi
  if [[ "$(read_state "$LAST_SKIP_FILE")" != "$message" ]]; then
    log "スキップ: $message"
    printf '%s\n' "$message" >"$LAST_SKIP_FILE"
  fi
}

read_state() {
  if [[ -f "$1" ]]; then
    head -n 1 "$1"
  fi
}

short() {
  printf '%s' "${1:0:7}"
}

# HEALTH_URL がリダイレクト先も含めて 2xx を返すまで待つ
# Spring Security は Accept: text/html のときだけログイン画面へ転送し、それ以外には 401 を返すため、
# ブラウザと同じくログイン画面が表示されることを確かめるよう Accept を付ける。
wait_healthy() {
  local deadline=$((SECONDS + HEALTH_TIMEOUT))
  while ((SECONDS < deadline)); do
    if curl -fsL --max-time 5 -H 'Accept: text/html' -o /dev/null "$HEALTH_URL"; then
      return 0
    fi
    sleep 2
  done
  return 1
}

main "$@"
