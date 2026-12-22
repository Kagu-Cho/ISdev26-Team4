package oit.is.team7.isdev26team4.game;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import oit.is.team7.isdev26team4.game.MovementService.GameStatus;
import oit.is.team7.isdev26team4.result.GraduationService.EnrollmentStatus;

/**
 * 試合状態・参加者状態・半期結果・冪等性記録を保存する（docs/game-api.md 6. 永続化契約）。
 * 競合制御は version による楽観ロックで行い、更新は「保存済み version が期待値と一致するときだけ」成功する。
 * 手番・月の計算（#7・#12）や結果画面への接続（#12・#13）は扱わない。
 * 同じクラス内のメソッド呼び出しには @Transactional が効かないため、クラス全体に付けて引数の少ない版も1つのトランザクションにする。
 */
@Repository
@Transactional
public class GameRepository {

  public enum AssessmentResult {
    PENDING, PASSED, REMEDIAL
  }

  /** 参加者1人分の保存状態。loginName は人間参加者のログイン名で、CPUは null。 */
  public record PlayerState(
      UUID participantId,
      int playerNumber,
      String loginName,
      String displayName,
      int squareId,
      int credits,
      int academic,
      int connections,
      int money,
      boolean cpu,
      boolean circleMember,
      EnrollmentStatus enrollmentStatus,
      int repeatYears,
      boolean hasReachedGoal,
      int firstGoalMonth,
      int graduationRank,
      boolean worst,
      int lastAssessmentMonth,
      int intensiveCourses,
      int nextPassRateBonus,
      int nextPastExams,
      int nextDropCourses) {
    public PlayerState {
      if (participantId == null || displayName == null || displayName.isBlank() || enrollmentStatus == null) {
        throw new IllegalArgumentException("参加者ID・表示名・在籍状態は必須です");
      }
      if (cpu == (loginName != null)) {
        throw new IllegalArgumentException("人間参加者はログイン名が必須、CPUはログイン名なしです");
      }
    }

    /** 集中講義・次の半期の補正がない状態で作る。これらを追加する前からの呼び出し元用。 */
    public PlayerState(UUID participantId, int playerNumber, String loginName, String displayName,
        int squareId, int credits, int academic, int connections, int money, boolean cpu,
        boolean circleMember, EnrollmentStatus enrollmentStatus, int repeatYears, boolean hasReachedGoal,
        int firstGoalMonth, int graduationRank, boolean worst, int lastAssessmentMonth) {
      this(participantId, playerNumber, loginName, displayName, squareId, credits, academic, connections,
          money, cpu, circleMember, enrollmentStatus, repeatYears, hasReachedGoal, firstGoalMonth,
          graduationRank, worst, lastAssessmentMonth, 0, 0, 0, 0);
    }
  }

  /**
   * 試合1件の保存状態。players は playerNumber 昇順で返す。
   * turnOrder は手番順の参加者IDで、players と同じ参加者をちょうど1回ずつ含む。
   */
  public record GameState(
      UUID gameId,
      GameStatus status,
      int month,
      int currentPlayerNumber,
      List<UUID> turnOrder,
      List<PlayerState> players,
      long version) {
    public GameState {
      if (gameId == null || status == null || turnOrder == null || players == null) {
        throw new IllegalArgumentException("ゲームID・状態・手番順・参加者は必須です");
      }
      // List.of で作ったリストは contains(null) が例外になるため、stream で確認する
      if (players.size() > 4 || players.stream().anyMatch(Objects::isNull)
          || turnOrder.stream().anyMatch(Objects::isNull)) {
        throw new IllegalArgumentException("参加者は4人までで、nullを含められません");
      }
      players = players.stream().sorted(Comparator.comparingInt(PlayerState::playerNumber)).toList();
      turnOrder = List.copyOf(turnOrder);
      Set<UUID> ids = new HashSet<>();
      players.forEach(p -> ids.add(p.participantId()));
      if (ids.size() != players.size() || turnOrder.size() != players.size()
          || !ids.equals(new HashSet<>(turnOrder))) {
        throw new IllegalArgumentException("turnOrder は参加者全員を1回ずつ含む必要があります");
      }
      // playerNumber・turnOrder の重複は DB ではなくここで防ぐ（入れ替えを保存できるよう DB の一意制約は置かない）
      if (players.stream().map(PlayerState::playerNumber).distinct().count() != players.size()) {
        throw new IllegalArgumentException("playerNumber が重複しています");
      }
    }
  }

  /** 半期判定の科目別結果1件。 */
  public record AssessmentRecord(
      UUID participantId, int assessmentMonth, int subjectNumber, AssessmentResult result, int earnedCredits) {
    public AssessmentRecord {
      if (participantId == null || result == null) {
        throw new IllegalArgumentException("参加者IDと判定結果は必須です");
      }
    }
  }

  /** 冪等性記録。同じ requestId の再送には保存済みのステータスと本文を返すために使う。 */
  public record RequestRecord(
      String requestId, String username, String endpoint, String fingerprint,
      int httpStatus, String responseBody, Instant createdAt) {
    public RequestRecord {
      if (requestId == null || requestId.isBlank() || username == null || endpoint == null
          || fingerprint == null || responseBody == null || createdAt == null) {
        throw new IllegalArgumentException("冪等性記録の項目が不足しています");
      }
    }
  }

  private final JdbcTemplate jdbc;

  public GameRepository(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** 新しい試合を version 0 で保存する。ゲーム作成時の requestId は同じトランザクションで保存する（不要なら null）。 */
  @Transactional
  public void insert(GameState state, RequestRecord request) {
    if (state.version() != 0) {
      throw new IllegalArgumentException("新しい試合の version は0です");
    }
    jdbc.update("INSERT INTO game (game_id, status, game_month, current_player_number, version) "
        + "VALUES (?, ?, ?, ?, 0)",
        state.gameId().toString(), state.status().name(), state.month(), state.currentPlayerNumber());
    mergePlayers(state);
    if (request != null) {
      insertRequest(request);
    }
  }

  public void insert(GameState state) {
    insert(state, null);
  }

  /**
   * 試合本体と参加者を1つの SELECT（LEFT JOIN）で読む。
   * 別々の SELECT にすると、READ COMMITTED では間に確定した更新が混ざり、
   * 更新前の月・version と更新後の位置を組み合わせた状態を返してしまうため。
   */
  @Transactional(readOnly = true)
  public Optional<GameState> findById(UUID gameId) {
    List<PlayerState> players = new ArrayList<>();
    TreeMap<Integer, UUID> turnOrder = new TreeMap<>();
    Object[] header = new Object[4];
    jdbc.query("SELECT g.status AS g_status, g.game_month AS g_month, "
        + "g.current_player_number AS g_current, g.version AS g_version, p.* "
        + "FROM game g LEFT JOIN game_player p ON p.game_id = g.game_id "
        + "WHERE g.game_id = ? ORDER BY p.player_number",
        (RowCallbackHandler) rs -> {
          header[0] = GameStatus.valueOf(rs.getString("g_status"));
          header[1] = rs.getInt("g_month");
          header[2] = rs.getInt("g_current");
          header[3] = rs.getLong("g_version");
          if (rs.getString("participant_id") != null) {
            PlayerState p = toPlayer(rs);
            players.add(p);
            turnOrder.put(rs.getInt("turn_order"), p.participantId());
          }
        },
        gameId.toString());
    if (header[0] == null) {
      return Optional.empty();
    }
    return Optional.of(new GameState(gameId, (GameStatus) header[0], (int) header[1], (int) header[2],
        new ArrayList<>(turnOrder.values()), players, (long) header[3]));
  }

  public boolean update(GameState next, long expectedVersion) {
    return update(next, expectedVersion, List.of(), null);
  }

  /**
   * 保存済み version が expectedVersion と一致するときだけ、試合・参加者・半期結果・冪等性記録をまとめて保存する。
   * 一致しなければ何も変更せず false を返す（呼び出し側は 409 Conflict にする）。成功後の version は expectedVersion + 1。
   * next.version() は使わない。requestId が保存済みなら DuplicateKeyException になり、全体が取り消される。
   * 参加者は next に含まれる人を追加・更新する。削除はしない（退出機能は共有仕様にない）。
   * 保存済みの参加者が next に1人でも欠けていれば IllegalArgumentException とし、全体を取り消す
   * （欠けた人の行が古い turn_order のまま残り、手番順が重複して読み出せなくなるのを防ぐ）。
   * 手番順（turnOrder）と playerNumber は入れ替えて保存できる（#5 の開始時に順番を確定し直す場合を想定）。
   */
  @Transactional
  public boolean update(GameState next, long expectedVersion, List<AssessmentRecord> assessments,
      RequestRecord request) {
    // 条件付きUPDATEで行ロックを取り、同時更新のうち1件だけを成功させる
    int updated = jdbc.update("UPDATE game SET status = ?, game_month = ?, current_player_number = ?, "
        + "version = version + 1 WHERE game_id = ? AND version = ?",
        next.status().name(), next.month(), next.currentPlayerNumber(),
        next.gameId().toString(), expectedVersion);
    if (updated == 0) {
      return false;
    }
    // ロックを持ったまま確認するので、確認と保存の間に別の参加が割り込むことはない
    Set<String> nextIds = new HashSet<>();
    next.players().forEach(p -> nextIds.add(p.participantId().toString()));
    List<String> savedIds = jdbc.queryForList(
        "SELECT participant_id FROM game_player WHERE game_id = ?", String.class, next.gameId().toString());
    if (!nextIds.containsAll(savedIds)) {
      throw new IllegalArgumentException("保存済みの参加者がすべて含まれていません");
    }
    mergePlayers(next);
    for (AssessmentRecord a : assessments) {
      jdbc.update("INSERT INTO assessment_result (game_id, participant_id, assessment_month, subject_number, "
          + "result, earned_credits) VALUES (?, ?, ?, ?, ?, ?)",
          next.gameId().toString(), a.participantId().toString(), a.assessmentMonth(), a.subjectNumber(),
          a.result().name(), a.earnedCredits());
    }
    if (request != null) {
      insertRequest(request);
    }
    return true;
  }

  @Transactional(readOnly = true)
  public List<AssessmentRecord> findAssessmentResults(UUID gameId, int assessmentMonth) {
    return jdbc.query("SELECT participant_id, assessment_month, subject_number, result, earned_credits "
        + "FROM assessment_result WHERE game_id = ? AND assessment_month = ? "
        + "ORDER BY participant_id, subject_number",
        (rs, i) -> new AssessmentRecord(
            UUID.fromString(rs.getString("participant_id")),
            rs.getInt("assessment_month"),
            rs.getInt("subject_number"),
            AssessmentResult.valueOf(rs.getString("result")),
            rs.getInt("earned_credits")),
        gameId.toString(), assessmentMonth);
  }

  @Transactional(readOnly = true)
  public Optional<RequestRecord> findRequest(String requestId) {
    return jdbc.query("SELECT * FROM request_record WHERE request_id = ?",
        (rs, i) -> new RequestRecord(
            rs.getString("request_id"),
            rs.getString("username"),
            rs.getString("endpoint"),
            rs.getString("fingerprint"),
            rs.getInt("http_status"),
            rs.getString("response_body"),
            rs.getTimestamp("created_at").toInstant()),
        requestId).stream().findFirst();
  }

  // 既存の参加者は UPDATE、いなければ INSERT する（H2 の MERGE ... KEY は制約検査中に内部エラーになるため使わない）
  private void mergePlayers(GameState state) {
    for (PlayerState p : state.players()) {
      Object[] values = {
          p.playerNumber(), state.turnOrder().indexOf(p.participantId()), p.loginName(), p.displayName(),
          p.squareId(), p.credits(), p.academic(), p.connections(), p.money(), p.cpu(), p.circleMember(),
          p.enrollmentStatus().name(), p.repeatYears(), p.hasReachedGoal(), p.firstGoalMonth(),
          p.graduationRank(), p.worst(), p.lastAssessmentMonth(), p.intensiveCourses(),
          p.nextPassRateBonus(), p.nextPastExams(), p.nextDropCourses(),
          state.gameId().toString(), p.participantId().toString() };
      int updated = jdbc.update("UPDATE game_player SET player_number = ?, turn_order = ?, login_name = ?, "
          + "display_name = ?, square_id = ?, credits = ?, academic = ?, connections = ?, money = ?, cpu = ?, "
          + "circle_member = ?, enrollment_status = ?, repeat_years = ?, has_reached_goal = ?, "
          + "first_goal_month = ?, graduation_rank = ?, worst = ?, last_assessment_month = ?, "
          + "intensive_courses = ?, next_pass_rate_bonus = ?, next_past_exams = ?, next_drop_courses = ? "
          + "WHERE game_id = ? AND participant_id = ?", values);
      if (updated == 0) {
        jdbc.update("INSERT INTO game_player (player_number, turn_order, login_name, display_name, square_id, "
            + "credits, academic, connections, money, cpu, circle_member, enrollment_status, repeat_years, "
            + "has_reached_goal, first_goal_month, graduation_rank, worst, last_assessment_month, "
            + "intensive_courses, next_pass_rate_bonus, next_past_exams, next_drop_courses, game_id, "
            + "participant_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            values);
      }
    }
  }

  private void insertRequest(RequestRecord r) {
    jdbc.update("INSERT INTO request_record (request_id, username, endpoint, fingerprint, http_status, "
        + "response_body, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
        r.requestId(), r.username(), r.endpoint(), r.fingerprint(), r.httpStatus(), r.responseBody(),
        Timestamp.from(r.createdAt()));
  }

  private static PlayerState toPlayer(ResultSet rs) throws SQLException {
    return new PlayerState(
        UUID.fromString(rs.getString("participant_id")),
        rs.getInt("player_number"),
        rs.getString("login_name"),
        rs.getString("display_name"),
        rs.getInt("square_id"),
        rs.getInt("credits"),
        rs.getInt("academic"),
        rs.getInt("connections"),
        rs.getInt("money"),
        rs.getBoolean("cpu"),
        rs.getBoolean("circle_member"),
        EnrollmentStatus.valueOf(rs.getString("enrollment_status")),
        rs.getInt("repeat_years"),
        rs.getBoolean("has_reached_goal"),
        rs.getInt("first_goal_month"),
        rs.getInt("graduation_rank"),
        rs.getBoolean("worst"),
        rs.getInt("last_assessment_month"),
        rs.getInt("intensive_courses"),
        rs.getInt("next_pass_rate_bonus"),
        rs.getInt("next_past_exams"),
        rs.getInt("next_drop_courses"));
  }
}
