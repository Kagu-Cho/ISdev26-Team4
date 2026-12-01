package oit.is.team7.isdev26team4.game;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;

import oit.is.team7.isdev26team4.game.GameRepository.AssessmentRecord;
import oit.is.team7.isdev26team4.game.GameRepository.AssessmentResult;
import oit.is.team7.isdev26team4.game.GameRepository.GameState;
import oit.is.team7.isdev26team4.game.GameRepository.PlayerState;
import oit.is.team7.isdev26team4.game.GameRepository.RequestRecord;
import oit.is.team7.isdev26team4.game.MovementService.GameStatus;
import oit.is.team7.isdev26team4.result.GraduationService.EnrollmentStatus;

@SpringBootTest
@AutoConfigureTestDatabase
class GameRepositoryTest {

  @Autowired
  private GameRepository repository;

  @Autowired
  private JdbcTemplate jdbc;

  private final UUID gameId = UUID.randomUUID();
  private final UUID alice = UUID.randomUUID();
  private final UUID cpu1 = UUID.randomUUID();
  private final UUID cpu2 = UUID.randomUUID();
  private final UUID cpu3 = UUID.randomUUID();

  @BeforeEach
  void clearTables() {
    jdbc.update("DELETE FROM request_record");
    jdbc.update("DELETE FROM game");
  }

  private static PlayerState human(UUID id, int number, String login) {
    return new PlayerState(id, number, login, login, 1, 0, 50, 0, 10000, false, false,
        EnrollmentStatus.ENROLLED, 0, false, 0, 0, false, 0);
  }

  private static PlayerState cpu(UUID id, int number) {
    return new PlayerState(id, number, null, "CPU " + number, 1, 0, 50, 0, 10000, true, false,
        EnrollmentStatus.ENROLLED, 0, false, 0, 0, false, 0);
  }

  private GameState newGame() {
    return new GameState(gameId, GameStatus.PLAYING, 1, 1, List.of(alice, cpu1, cpu2, cpu3),
        List.of(human(alice, 1, "alice"), cpu(cpu1, 2), cpu(cpu2, 3), cpu(cpu3, 4)), 0);
  }

  /** 1人目が手番を終えて月と手番が進んだ状態（version は呼び出し側が期待値で渡す）。 */
  private GameState advanced(GameState base, int month, int currentPlayer) {
    List<PlayerState> players = new ArrayList<>(base.players());
    PlayerState a = players.get(0);
    players.set(0, new PlayerState(a.participantId(), a.playerNumber(), a.loginName(), a.displayName(),
        a.squareId() + 4, a.credits(), a.academic() + 10, a.connections(), a.money(), a.cpu(),
        a.circleMember(), a.enrollmentStatus(), a.repeatYears(), a.hasReachedGoal(), a.firstGoalMonth(),
        a.graduationRank(), a.worst(), a.lastAssessmentMonth()));
    return new GameState(base.gameId(), base.status(), month, currentPlayer, base.turnOrder(), players,
        base.version());
  }

  private static RequestRecord request(String id) {
    return new RequestRecord(id, "alice", "POST /api/games/x/turns", "fp-" + id, 200, "{\"ok\":true}",
        Instant.now().truncatedTo(ChronoUnit.MILLIS));
  }

  // AC1
  @Test
  void 保存した試合状態を取得すると全項目が保存値と一致する() {
    PlayerState varied = new PlayerState(alice, 1, "alice", "学生A", 57, 38, 73, 6, 41000, false, true,
        EnrollmentStatus.REMEDIAL, 1, true, 21, 0, false, 18);
    GameState saved = new GameState(gameId, GameStatus.PLAYING, 19, 3, List.of(cpu2, alice, cpu1, cpu3),
        List.of(varied, cpu(cpu1, 2), cpu(cpu2, 3), cpu(cpu3, 4)), 0);
    repository.insert(saved);

    GameState found = repository.findById(gameId).orElseThrow();
    assertEquals(saved, found);
    PlayerState p = found.players().get(0);
    assertEquals(57, p.squareId());
    assertEquals(38, p.credits());
    assertEquals(41000, p.money());
    assertEquals(73, p.academic());
    assertEquals(6, p.connections());
    assertFalse(p.cpu());
    assertTrue(found.players().get(1).cpu());
    assertEquals(19, found.month());
    assertEquals(3, found.currentPlayerNumber());
    assertEquals(List.of(cpu2, alice, cpu1, cpu3), found.turnOrder());
  }

  // AC1
  @Test
  void 存在しない試合IDは空で返る() {
    assertTrue(repository.findById(UUID.randomUUID()).isEmpty());
  }

  // AC1・AC2
  @Test
  void versionが一致すれば更新されversionが1増える() {
    repository.insert(newGame());
    assertTrue(repository.update(advanced(newGame(), 1, 2), 0));

    GameState found = repository.findById(gameId).orElseThrow();
    assertEquals(1, found.version());
    assertEquals(2, found.currentPlayerNumber());
    assertEquals(5, found.players().get(0).squareId());
    assertEquals(60, found.players().get(0).academic());
  }

  // AC2 失敗例
  @Test
  void 古いversionでの更新は拒否され状態は変わらない() {
    repository.insert(newGame());
    assertTrue(repository.update(advanced(newGame(), 2, 1), 0));

    assertFalse(repository.update(advanced(newGame(), 3, 1), 0));

    GameState found = repository.findById(gameId).orElseThrow();
    assertEquals(1, found.version());
    assertEquals(2, found.month());
  }

  // AC2: 同じ version からの同時更新は1件だけ成功し、月は二重に進まない
  @Test
  void 同じversionからの同時更新は1件だけ成功し月と手番が二重に進まない() throws Exception {
    repository.insert(newGame());
    int threads = 8;
    CountDownLatch start = new CountDownLatch(1);
    ExecutorService executor = Executors.newFixedThreadPool(threads);
    try {
      List<Future<Boolean>> results = new ArrayList<>();
      for (int i = 0; i < threads; i++) {
        Callable<Boolean> task = () -> {
          start.await();
          return repository.update(advanced(newGame(), 2, 1), 0);
        };
        results.add(executor.submit(task));
      }
      start.countDown();
      int succeeded = 0;
      for (Future<Boolean> r : results) {
        if (r.get()) {
          succeeded++;
        }
      }
      assertEquals(1, succeeded);
    } finally {
      executor.shutdownNow();
    }

    GameState found = repository.findById(gameId).orElseThrow();
    assertEquals(1, found.version());
    assertEquals(2, found.month());
    assertEquals(5, found.players().get(0).squareId());
  }

  // AC2: 冪等性記録は状態更新と同じトランザクションで保存される
  @Test
  void 更新と同時にrequestIdと半期結果を保存できる() {
    repository.insert(newGame());
    List<AssessmentRecord> results = List.of(
        new AssessmentRecord(alice, 6, 1, AssessmentResult.PASSED, 2),
        new AssessmentRecord(alice, 6, 2, AssessmentResult.REMEDIAL, 0));
    RequestRecord req = request("req-1");

    assertTrue(repository.update(advanced(newGame(), 7, 1), 0, results, req));

    assertEquals(req, repository.findRequest("req-1").orElseThrow());
    assertEquals(results, repository.findAssessmentResults(gameId, 6));
    assertTrue(repository.findAssessmentResults(gameId, 12).isEmpty());
  }

  // AC2 失敗例: 保存済みの requestId で更新すると全体が取り消され、手番や月が進まない
  @Test
  void 保存済みのrequestIdで更新すると全体が取り消される() {
    repository.insert(newGame());
    assertTrue(repository.update(advanced(newGame(), 1, 2), 0, List.of(), request("req-1")));

    assertThrows(DuplicateKeyException.class,
        () -> repository.update(advanced(newGame(), 2, 1), 1, List.of(), request("req-1")));

    GameState found = repository.findById(gameId).orElseThrow();
    assertEquals(1, found.version());
    assertEquals(1, found.month());
    assertEquals(2, found.currentPlayerNumber());
  }

  // AC2 失敗例: 版が合っていても半期結果の保存に失敗したら、試合状態の更新も取り消される
  @Test
  void 半期結果を二重に保存しようとすると試合状態の更新も取り消される() {
    repository.insert(newGame());
    List<AssessmentRecord> results = List.of(new AssessmentRecord(alice, 6, 1, AssessmentResult.PASSED, 2));
    assertTrue(repository.update(advanced(newGame(), 7, 1), 0, results, null));

    assertThrows(DuplicateKeyException.class,
        () -> repository.update(advanced(newGame(), 8, 1), 1, results, null));

    assertEquals(7, repository.findById(gameId).orElseThrow().month());
  }

  // 境界値: 範囲外の値はDBの制約で保存されない
  @Test
  void 範囲外の学力は保存できない() {
    PlayerState invalid = new PlayerState(alice, 1, "alice", "alice", 1, 0, 101, 0, 0, false, false,
        EnrollmentStatus.ENROLLED, 0, false, 0, 0, false, 0);
    GameState state = new GameState(gameId, GameStatus.WAITING, 1, 0, List.of(alice), List.of(invalid), 0);
    assertThrows(DataIntegrityViolationException.class, () -> repository.insert(state));
    assertTrue(repository.findById(gameId).isEmpty());
  }

  /** 月・version・alice の位置がそろって進んだ状態（version v のとき 月 = v+1、位置 = v+1）。 */
  private GameState progressed(int month) {
    GameState base = newGame();
    List<PlayerState> players = new ArrayList<>(base.players());
    PlayerState a = players.get(0);
    players.set(0, new PlayerState(a.participantId(), a.playerNumber(), a.loginName(), a.displayName(),
        month, month, a.academic(), a.connections(), a.money(), a.cpu(), a.circleMember(),
        a.enrollmentStatus(), a.repeatYears(), a.hasReachedGoal(), a.firstGoalMonth(), a.graduationRank(),
        a.worst(), a.lastAssessmentMonth()));
    return new GameState(gameId, GameStatus.PLAYING, month, 1, base.turnOrder(), players, 0);
  }

  private static PlayerState renumber(PlayerState p, int playerNumber) {
    return new PlayerState(p.participantId(), playerNumber, p.loginName(), p.displayName(), p.squareId(),
        p.credits(), p.academic(), p.connections(), p.money(), p.cpu(), p.circleMember(),
        p.enrollmentStatus(), p.repeatYears(), p.hasReachedGoal(), p.firstGoalMonth(), p.graduationRank(),
        p.worst(), p.lastAssessmentMonth());
  }

  // AC1・AC2: 読み取りと更新が重なっても、更新前と更新後が混ざった状態を返さない
  @Test
  void 更新中に読み取っても更新前と更新後が混ざった状態を返さない() throws Exception {
    repository.insert(progressed(1));
    int updates = 80;
    ExecutorService executor = Executors.newFixedThreadPool(3);
    try {
      Future<?> writer = executor.submit(() -> {
        for (int v = 0; v < updates; v++) {
          assertTrue(repository.update(progressed(v + 2), v));
        }
      });
      List<Future<Integer>> readers = new ArrayList<>();
      for (int r = 0; r < 2; r++) {
        readers.add(executor.submit(() -> {
          int reads = 0;
          while (!writer.isDone()) {
            GameState s = repository.findById(gameId).orElseThrow();
            assertEquals(s.version() + 1, s.month(), "月とversionがずれています: " + s);
            assertEquals(s.month(), s.players().get(0).squareId(), "月と位置がずれています: " + s);
            assertEquals(s.players().get(0).squareId(), s.players().get(0).credits());
            assertEquals(4, s.turnOrder().size());
            reads++;
          }
          return reads;
        }));
      }
      writer.get();
      for (Future<Integer> reader : readers) {
        assertTrue(reader.get() > 0);
      }
    } finally {
      executor.shutdownNow();
    }
    assertEquals(updates, repository.findById(gameId).orElseThrow().version());
  }

  // P2: 開始時に順番を決め直す場合に備え、手番順と playerNumber を入れ替えて保存できる
  @Test
  void 手番順とplayerNumberを入れ替えて保存できる() {
    repository.insert(newGame());
    List<PlayerState> players = newGame().players();
    List<PlayerState> swapped = List.of(renumber(players.get(0), 4), renumber(players.get(1), 3),
        renumber(players.get(2), 2), renumber(players.get(3), 1));
    GameState reordered = new GameState(gameId, GameStatus.PLAYING, 1, 1,
        List.of(cpu3, cpu2, cpu1, alice), swapped, 0);

    assertTrue(repository.update(reordered, 0));

    GameState found = repository.findById(gameId).orElseThrow();
    assertEquals(List.of(cpu3, cpu2, cpu1, alice), found.turnOrder());
    assertEquals(cpu3, found.players().get(0).participantId());
    assertEquals(4, found.players().stream().filter(p -> p.participantId().equals(alice))
        .findFirst().orElseThrow().playerNumber());
  }

  // AC2 失敗例: 既存参加者を欠いた状態での更新は拒否され、保存状態と version が維持される
  @Test
  void 既存参加者を欠いた状態での更新は拒否され保存状態が維持される() {
    GameState saved = new GameState(gameId, GameStatus.WAITING, 1, 0, List.of(cpu1, alice),
        List.of(human(alice, 1, "alice"), cpu(cpu1, 2)), 0);
    repository.insert(saved);
    GameState onlyAlice = new GameState(gameId, GameStatus.WAITING, 2, 0, List.of(alice),
        List.of(human(alice, 1, "alice")), 0);

    assertThrows(IllegalArgumentException.class, () -> repository.update(onlyAlice, 0));

    GameState found = repository.findById(gameId).orElseThrow();
    assertEquals(saved, found);
    assertEquals(0, found.version());
    assertEquals(1, found.month());
    assertEquals(List.of(cpu1, alice), found.turnOrder());
  }

  // 参加者を追加する更新（参加登録）は、既存参加者を含めていれば保存できる
  @Test
  void 既存参加者を含めて参加者を追加できる() {
    repository.insert(new GameState(gameId, GameStatus.WAITING, 1, 0, List.of(alice),
        List.of(human(alice, 1, "alice")), 0));
    GameState joined = new GameState(gameId, GameStatus.WAITING, 1, 0, List.of(alice, cpu1),
        List.of(human(alice, 1, "alice"), cpu(cpu1, 2)), 0);

    assertTrue(repository.update(joined, 0));

    GameState found = repository.findById(gameId).orElseThrow();
    assertEquals(List.of(alice, cpu1), found.turnOrder());
    assertEquals(1, found.version());
  }

  // AC2 失敗例: 参加者の保存に失敗したら、先に行った試合の更新（version・月）も取り消される
  @Test
  void 参加者の保存に失敗すると試合の更新も取り消される() {
    repository.insert(newGame());
    GameState next = advanced(newGame(), 2, 1);
    PlayerState a = next.players().get(0);
    PlayerState broken = new PlayerState(a.participantId(), 1, "alice", "alice", 1, 0, 101, 0, 0, false, false,
        EnrollmentStatus.ENROLLED, 0, false, 0, 0, false, 0);
    List<PlayerState> players = new ArrayList<>(next.players());
    players.set(0, broken);
    GameState invalid = new GameState(gameId, GameStatus.PLAYING, 2, 1, next.turnOrder(), players, 0);

    assertThrows(DataIntegrityViolationException.class, () -> repository.update(invalid, 0));

    GameState found = repository.findById(gameId).orElseThrow();
    assertEquals(0, found.version());
    assertEquals(1, found.month());
  }

  @Test
  void 不正な試合状態は作れない() {
    assertThrows(IllegalArgumentException.class, () -> new GameState(gameId, GameStatus.PLAYING, 1, 1,
        List.of(alice), List.of(human(alice, 1, "alice"), cpu(cpu1, 2)), 0));
    assertThrows(IllegalArgumentException.class, () -> new GameState(gameId, GameStatus.PLAYING, 1, 1,
        List.of(alice, cpu1), List.of(human(alice, 1, "alice"), cpu(cpu1, 1)), 0));
    assertThrows(IllegalArgumentException.class, () -> human(alice, 1, null));
    assertThrows(IllegalArgumentException.class,
        () -> new PlayerState(cpu1, 2, "x", "CPU", 1, 0, 50, 0, 0, true, false,
            EnrollmentStatus.ENROLLED, 0, false, 0, 0, false, 0));
    assertThrows(IllegalArgumentException.class,
        () -> repository.insert(new GameState(gameId, GameStatus.WAITING, 1, 0, List.of(), List.of(), 3)));
  }
}
