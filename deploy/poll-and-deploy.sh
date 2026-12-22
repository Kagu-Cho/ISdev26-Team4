#!/usr/bin/env bash
# 共有サーバー用の自動配置スクリプト（Issue #52）
#
# origin/<DEPLOY_BRANCH> を確認し、配置済みコミットと違えば
#   fast-forward → clean bootJar → jar の入れ替え → 再起動 → 起動確認
# を行う。起動確認に失敗したら前の版の jar に戻す。
# isdev26team4-deploy.timer から2分ごとに実行される想定。
#
# 使い方:
#   bash deploy/poll-and-deploy.sh             通常の実行
#   bash deploy/poll-and-deploy.sh --dry-run   git fetch だけを行い、配置するかの判定を表示する（merge・ビルド・再起動をしない）
#   bash deploy/poll-and-deploy.sh --force     配置済み・失敗済みのコミットでも配置し直す
#   bash deploy/poll-and-deploy.sh --rollback  1つ前の版の jar に手動で戻す（戻した版は新しいコミットか --force まで再配置しない）
#
# 環境変数（すべて省略可）:
#   REPO_DIR              リポジトリの場所（既定: このスクリプトの1つ上のフォルダ）
#   STATE_DIR             配置の記録・ログ・jar の置き場所（既定: ~/.local/state/isdev26team4）
#   DEPLOY_BRANCH         追従するブランチ（既定: main。検証用ブランチで試すときだけ変える）
#   APP_SERVICE           再起動する systemd ユーザーサービス（既定: isdev26team4.service）
#   APP_PORT              アプリが待ち受けるポート（既定: 80）
#   HEALTH_URL            起動確認に使う URL（既定: http://localhost/Enter/1）
#   HEALTH_TIMEOUT        起動確認を待つ秒数（既定: 60）
#   BUILD_RETRY_MAX       同じコミットのビルドを試す最大回数（既定: 3）
#   BUILD_RETRY_INTERVAL  ビルド失敗後、同じコミットを試し直すまでの秒数（既定: 1800）
#   CHECK_PORT_OWNER      起動確認で、再起動後のサービスのプロセスがポートで起動したかを journal で確かめる（既定: true）
#
# 状態ファイル（STATE_DIR 配下）:
#   deployed-commit   起動確認に通って動いている版のコミット
#   current-commit    current.jar を作ったコミット（起動確認前を含む）
#   previous-commit   previous.jar を作ったコミット
#   failed-commit     配置に失敗したコミット・試した回数・時刻・種類（build / startup / manual）
#
# スクリプト自体も git merge で書き換わるため、処理はすべて main 関数に入れ、
# 最後の行で呼び出してそのまま exit する（書き換わった後のファイルの続きを読まない）。

set -Eeuo pipefail

main() {
  local script_dir
  script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

  REPO_DIR="${REPO_DIR:-$(cd "$script_dir/.." && pwd)}"
  STATE_DIR="${STATE_DIR:-$HOME/.local/state/isdev26team4}"
  DEPLOY_BRANCH="${DEPLOY_BRANCH:-main}"
  APP_SERVICE="${APP_SERVICE:-isdev26team4.service}"
  APP_PORT="${APP_PORT:-80}"
  HEALTH_URL="${HEALTH_URL:-http://localhost/Enter/1}"
  HEALTH_TIMEOUT="${HEALTH_TIMEOUT:-60}"
  BUILD_RETRY_MAX="${BUILD_RETRY_MAX:-3}"
  BUILD_RETRY_INTERVAL="${BUILD_RETRY_INTERVAL:-1800}"
  CHECK_PORT_OWNER="${CHECK_PORT_OWNER:-true}"

  APP_DIR="$REPO_DIR/isdev26team4"
  DEPLOYED_FILE="$STATE_DIR/deployed-commit"
  CURRENT_COMMIT_FILE="$STATE_DIR/current-commit"
  PREVIOUS_COMMIT_FILE="$STATE_DIR/previous-commit"
  FAILED_FILE="$STATE_DIR/failed-commit"
  LAST_SKIP_FILE="$STATE_DIR/last-skip"
  LOG_FILE="$STATE_DIR/deploy.log"
  BUILD_LOG="$STATE_DIR/build.log"
  CURRENT_JAR="$STATE_DIR/current.jar"
  PREVIOUS_JAR="$STATE_DIR/previous.jar"

  DRY_RUN=false
  FORCE=false
  ROLLBACK=false
  local arg
  for arg in "$@"; do
    case "$arg" in
      --dry-run) DRY_RUN=true ;;
      --force) FORCE=true ;;
      --rollback) ROLLBACK=true ;;
      -h|--help) sed -n '2,35p' "${BASH_SOURCE[0]}"; return 0 ;;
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

  # 想定外のコマンド失敗でも、記録を残さずに終わらないようにする
  SWAPPED=false
  DEPLOY_TARGET=""
  trap 'on_error "$?" "$LINENO" "$BASH_COMMAND"' ERR

  if [[ "$ROLLBACK" == true ]]; then
    manual_rollback
    return
  fi

  local fetch_err
  if ! fetch_err="$(git -C "$REPO_DIR" fetch --quiet origin "$DEPLOY_BRANCH" 2>&1)"; then
    skip "git fetch に失敗しました: $(printf '%s' "$fetch_err" | tr '\n' ' ')"
    return 1
  fi

  local target deployed
  target="$(git -C "$REPO_DIR" rev-parse "origin/$DEPLOY_BRANCH")"
  deployed="$(read_state "$DEPLOYED_FILE")"

  # AC2: 変化がなければ何もしない
  if [[ "$target" == "$deployed" && "$FORCE" == false ]]; then
    echo "変化なし: origin/$DEPLOY_BRANCH は配置済みコミット $(short "$target") と同じです。"
    if [[ "$DRY_RUN" == false ]]; then
      rm -f "$LAST_SKIP_FILE"
    fi
    return 0
  fi

  # AC3: 失敗したコミットを2分ごとに再ビルドしない
  # ビルド失敗だけは、一時的な原因（依存ライブラリの取得失敗など）に備えて間隔を空けて試し直す
  local f_commit="" f_attempts=0 f_epoch=0 f_kind=""
  if [[ -f "$FAILED_FILE" ]]; then
    read -r f_commit f_attempts f_epoch f_kind <"$FAILED_FILE" || true
  fi
  if [[ "$target" == "$f_commit" && "$FORCE" == false ]]; then
    local elapsed=$(( $(date +%s) - ${f_epoch:-0} ))
    if [[ "$f_kind" != "build" || "${f_attempts:-0}" -ge "$BUILD_RETRY_MAX" || "$elapsed" -lt "$BUILD_RETRY_INTERVAL" ]]; then
      echo "スキップ: $(short "$target") は配置に失敗したコミットです（種類: ${f_kind:-不明}、${f_attempts:-0} 回目）。新しいコミットを待ちます。"
      return 0
    fi
    echo "$(short "$target") のビルドを試し直します（前回の失敗から ${elapsed} 秒、${f_attempts} 回失敗）。"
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
    echo "[dry-run] git merge --ff-only・clean bootJar・再起動を行う判定です（実際には実行しません）。"
    return 0
  fi

  rm -f "$LAST_SKIP_FILE"
  log "配置開始: $(short "${deployed:-なし}") → $(short "$target")"

  local merge_err
  if ! merge_err="$(git -C "$REPO_DIR" merge --ff-only --quiet "$target" 2>&1)"; then
    # index.lock が残っているなど、作業ツリー側の問題。コミットの問題ではないので失敗扱いにしない
    log "git merge --ff-only に失敗しました。配置を中止します: $(printf '%s' "$merge_err" | tr '\n' ' ')"
    return 1
  fi

  # AC3: ビルドに失敗したら、動いているアプリには触らない
  # clean して、前回までの jar が build/libs に残らないようにする
  if ! (cd "$APP_DIR" && bash ./gradlew clean bootJar --no-daemon --quiet) >"$BUILD_LOG" 2>&1; then
    record_failure "$target" build "$f_commit" "$f_attempts"
    log "ビルド失敗: $(short "$target")。前の版のまま動かします。理由（build.log の末尾）:"
    tail -n 20 "$BUILD_LOG" | sed 's/^/    /' | tee -a "$LOG_FILE"
    return 1
  fi

  local jars=()
  mapfile -t jars < <(find "$APP_DIR/build/libs" -maxdepth 1 -name '*.jar' ! -name '*-plain.jar')
  if [[ "${#jars[@]}" -ne 1 ]]; then
    record_failure "$target" build "$f_commit" "$f_attempts"
    log "ビルド失敗: $(short "$target")。build/libs に実行用の jar が ${#jars[@]} 個あります（1個のはず）: ${jars[*]:-なし}"
    return 1
  fi

  # 前の版を退避してから入れ替える。
  # 退避するのは起動確認に通った jar だけ（未確認の jar で previous.jar を上書きしない）
  local current_commit
  current_commit="$(read_state "$CURRENT_COMMIT_FILE")"
  if [[ -z "$current_commit" && -f "$CURRENT_JAR" ]]; then
    current_commit="$deployed" # current-commit を記録する前の版からの移行
  fi
  if [[ -f "$CURRENT_JAR" && -n "$deployed" && "$current_commit" == "$deployed" && "$current_commit" != "$target" ]]; then
    replace_file "$CURRENT_JAR" "$PREVIOUS_JAR"
    echo "$current_commit" >"$PREVIOUS_COMMIT_FILE"
  elif [[ -f "$CURRENT_JAR" ]]; then
    local previous_commit
    previous_commit="$(read_state "$PREVIOUS_COMMIT_FILE")"
    echo "current.jar（$(short "${current_commit:-不明}")）は退避しません（起動確認前の版、または今回と同じ版のため）。previous.jar は $(short "${previous_commit:-不明}") のままです。"
  fi
  # ここから先で想定外の失敗が起きたら、on_error が前の版に戻す
  DEPLOY_TARGET="$target"
  SWAPPED=true
  replace_file "${jars[0]}" "$CURRENT_JAR"
  echo "$target" >"$CURRENT_COMMIT_FILE"

  if restart_and_wait; then
    SWAPPED=false
    echo "$target" >"$DEPLOYED_FILE"
    rm -f "$FAILED_FILE"
    log "配置成功: $(short "$target") で起動しました（$HEALTH_URL が応答）。"
    return 0
  fi

  # AC4: 起動確認に失敗したら前の版に戻す
  SWAPPED=false
  record_failure "$target" startup "" 0
  log "起動確認失敗: $(short "$target") が ${HEALTH_TIMEOUT} 秒以内に起動確認に通りません。"
  rollback_to_previous || true
  return 1
}

# previous.jar に戻して再起動し、記録を合わせる
rollback_to_previous() {
  local previous_commit
  previous_commit="$(read_state "$PREVIOUS_COMMIT_FILE")"
  if [[ ! -f "$PREVIOUS_JAR" ]]; then
    log "前の版の jar がないため戻せません。journalctl --user -u $APP_SERVICE を確認してください。"
    return 1
  fi
  log "前の版 $(short "${previous_commit:-不明}") に戻します。"
  replace_file "$PREVIOUS_JAR" "$CURRENT_JAR"
  if [[ -n "$previous_commit" ]]; then
    echo "$previous_commit" >"$CURRENT_COMMIT_FILE"
  else
    rm -f "$CURRENT_COMMIT_FILE"
  fi
  if restart_and_wait; then
    if [[ -n "$previous_commit" ]]; then
      echo "$previous_commit" >"$DEPLOYED_FILE"
    fi
    log "前の版 $(short "${previous_commit:-不明}") で起動し直しました。"
    return 0
  fi
  rm -f "$DEPLOYED_FILE"
  log "前の版でも起動確認に失敗しました。journalctl --user -u $APP_SERVICE を確認してください。"
  return 1
}

# --rollback: 手動で1つ前の版に戻す。戻した版は、新しいコミットか --force まで自動で配置しない
manual_rollback() {
  local current_commit
  current_commit="$(read_state "$CURRENT_COMMIT_FILE")"
  current_commit="${current_commit:-$(read_state "$DEPLOYED_FILE")}"
  if [[ "$DRY_RUN" == true ]]; then
    echo "[dry-run] $(short "${current_commit:-不明}") から前の版 $(short "$(read_state "$PREVIOUS_COMMIT_FILE")") に戻す判定です（実際には実行しません）。"
    return 0
  fi
  log "手動ロールバック: $(short "${current_commit:-不明}") から前の版に戻します。"
  if [[ -n "$current_commit" ]]; then
    record_failure "$current_commit" manual "" 0
  fi
  rollback_to_previous
}

# 失敗を記録する: <コミット> <回数> <時刻> <種類>
record_failure() {
  local commit="$1" kind="$2" prev_commit="$3" prev_attempts="$4" attempts=1
  if [[ "$commit" == "$prev_commit" ]]; then
    attempts=$(( ${prev_attempts:-0} + 1 ))
  fi
  echo "$commit $attempts $(date +%s) $kind" >"$FAILED_FILE"
}

# 動作中のプロセスが開いているファイルを直接書き換えないよう、一時ファイルにコピーしてから置き換える
replace_file() {
  cp -p "$1" "$2.new"
  mv -f "$2.new" "$2"
}

# 再起動して、再起動後のサービスのプロセスが起動確認に通るまで待つ
restart_and_wait() {
  local old_pid
  old_pid="$(main_pid)"
  if ! systemctl --user restart "$APP_SERVICE"; then
    log "systemctl --user restart $APP_SERVICE に失敗しました。"
    return 1
  fi
  wait_healthy "$old_pid"
}

main_pid() {
  systemctl --user show -p MainPID --value "$APP_SERVICE" 2>/dev/null || echo 0
}

# 次をすべて満たすまで HEALTH_TIMEOUT 秒待つ:
#   - サービスが active で、MainPID が再起動前と違う（今回起動したプロセスである）
#   - そのプロセスの journal に APP_PORT で起動したログがある（手動の bootRun などがポートを持っているのではない）
#   - HEALTH_URL がリダイレクト先も含めて 2xx を返す
# Spring Security は Accept: text/html のときだけログイン画面へ転送し、それ以外には 401 を返すため、
# ブラウザと同じくログイン画面が表示されることを確かめるよう Accept を付ける。
wait_healthy() {
  local old_pid="$1" pid
  local deadline=$((SECONDS + HEALTH_TIMEOUT))
  while ((SECONDS < deadline)); do
    pid="$(main_pid)"
    if [[ "$(systemctl --user is-active "$APP_SERVICE" 2>/dev/null || true)" == "active" ]] &&
      [[ -n "$pid" && "$pid" != "0" && "$pid" != "$old_pid" ]] &&
      owns_port "$pid" &&
      curl -fsL --max-time 5 -H 'Accept: text/html' -o /dev/null "$HEALTH_URL"; then
      return 0
    fi
    sleep 2
  done
  return 1
}

# プロセス $1 自身が APP_PORT で起動したか（そのプロセスの journal に Spring Boot の起動ログがあるか）。
# java には cap_net_bind_service が付いているため、同じユーザーでも /proc/<pid>/fd や ss -p では
# ソケットの持ち主を確かめられない。ポートが使用中なら Spring Boot は起動に失敗して終了する。
owns_port() {
  if [[ "$CHECK_PORT_OWNER" != true ]]; then
    return 0
  fi
  # grep -q は途中で読むのをやめ、pipefail の下で journalctl が SIGPIPE になるため使わない
  journalctl --user -u "$APP_SERVICE" _PID="$1" -o cat --no-pager 2>/dev/null |
    grep -F "Tomcat started on port $APP_PORT " >/dev/null
}

# set -e で止まる前に、どこで失敗したかを残す。jar を入れ替えた後なら前の版に戻す
on_error() {
  local status="$1" line="$2" command="$3"
  trap - ERR
  set +e
  # 自分で記録してから失敗を返す関数（main・ロールバック）は、そのままの終了コードで終える
  case "$command" in
    'main "$@"' | manual_rollback | rollback_to_previous) exit "$status" ;;
  esac
  log "想定外のエラーで中断しました（行 $line: $command、終了コード $status）。"
  if [[ "$SWAPPED" == true ]]; then
    record_failure "$DEPLOY_TARGET" startup "" 0
    rollback_to_previous
  fi
  exit 1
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

main "$@"; exit $?
