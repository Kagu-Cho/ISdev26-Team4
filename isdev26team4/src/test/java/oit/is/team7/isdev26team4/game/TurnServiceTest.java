package oit.is.team7.isdev26team4.game;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import java.security.Principal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.random.RandomGenerator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;
import org.thymeleaf.spring6.view.ThymeleafViewResolver;

import oit.is.team7.isdev26team4.event.MonthlyActionService;
import oit.is.team7.isdev26team4.event.MonthlyActionService.MonthlyAction;
import oit.is.team7.isdev26team4.exam.SemesterExamService;
import oit.is.team7.isdev26team4.game.GameRepository.AssessmentRecord;
import oit.is.team7.isdev26team4.game.GameRepository.GameState;
import oit.is.team7.isdev26team4.game.GameRepository.PlayerState;
import oit.is.team7.isdev26team4.game.MovementService.GameStatus;
import oit.is.team7.isdev26team4.game.MovementService.LandingEventType;
import oit.is.team7.isdev26team4.game.TurnService.TurnExecutionResult;
import oit.is.team7.isdev26team4.result.GraduationService;
import oit.is.team7.isdev26team4.result.GraduationService.EnrollmentStatus;

@SpringBootTest
@AutoConfigureMockMvc(addFilters = false)
@AutoConfigureTestDatabase
@DisplayName("Issue #12 手番進行・CPU連続手番・半期決算・盤面PRG統合")
class TurnServiceTest {

  private static final Pattern REQUEST_ID_PATTERN = Pattern.compile("name=\"requestId\" value=\"([^\"]+)\"");
  private static final Pattern VERSION_PATTERN = Pattern.compile("name=\"version\" value=\"(\\d+)\"");
  private static final Pattern CSRF_PATTERN = Pattern.compile("name=\"_csrf\" value=\"([^\"]+)\"");

  @Autowired
  private WebApplicationContext webApplicationContext;

  @Autowired
  private ThymeleafViewResolver thymeleafViewResolver;

  @Autowired
  private GameRepository gameRepository;

  @Autowired
  private BoardSquareRepository boardSquareRepository;

  @Autowired
  private MonthlyActionService monthlyActionService;

  @Autowired
  private GraduationService graduationService;

  @Autowired
  private JdbcTemplate jdbcTemplate;

  @Autowired
  private MockMvc mockMvc;

  private UUID gameId;
  private UUID p1Id;
  private UUID p2Id;
  private UUID p3Id;
  private UUID p4Id;

  @BeforeEach
  void resetDatabase() {
    jdbcTemplate.update("DELETE FROM request_record");
    jdbcTemplate.update("DELETE FROM game");
    gameId = UUID.randomUUID();
    p1Id = UUID.randomUUID();
    p2Id = UUID.randomUUID();
    p3Id = UUID.randomUUID();
    p4Id = UUID.randomUUID();
  }

  private TurnService newFixedTurnService(int fixedDice, int fixedCpuActionIdx, double fixedExchangeRoll,
      double fixedExamRoll) {
    return newFixedTurnService(gameRepository, fixedDice, fixedCpuActionIdx, fixedExchangeRoll, fixedExamRoll);
  }

  private TurnService newFixedTurnService(GameRepository repository, int fixedDice, int fixedCpuActionIdx,
      double fixedExchangeRoll, double fixedExamRoll) {
    RandomGenerator diceRng = new SequenceRandom(new int[] { fixedDice }, new double[] { 0.0 });
    RandomGenerator examRng = new SequenceRandom(new int[] { 0 }, new double[] { fixedExamRoll });
    RandomGenerator turnRng = new SequenceRandom(new int[] { fixedCpuActionIdx }, new double[] { fixedExchangeRoll });
    return new TurnService(
        repository,
        new MovementService(diceRng, boardSquareRepository),
        monthlyActionService,
        new SemesterExamService(examRng),
        graduationService,
        turnRng);
  }

  private static PlayerState human(UUID id, int number, String login, int squareId, int credits,
      int academic, int connections, int money, boolean circleMember,
      EnrollmentStatus status, int repeatYears, boolean reachedGoal, int firstGoalMonth) {
    return new PlayerState(id, number, login, login + "表示", squareId, credits, academic, connections, money,
        false, circleMember, status, repeatYears, reachedGoal, firstGoalMonth, 0, false, 0);
  }

  private static PlayerState cpu(UUID id, int number, String name, int squareId, int credits,
      int academic, int connections, int money, boolean circleMember,
      EnrollmentStatus status, int repeatYears, boolean reachedGoal, int firstGoalMonth) {
    return new PlayerState(id, number, null, name, squareId, credits, academic, connections, money,
        true, circleMember, status, repeatYears, reachedGoal, firstGoalMonth, 0, false, 0);
  }

  private static Principal principal(String name) {
    return () -> name;
  }

  @Test
  @DisplayName("AC1/AC3: 人間の月次行動と移動・交流抽選後にCPU3人が連続進行し、月が2か月目へ進む")
  void humanTurnAndCpuChainAdvanceMonthAndStats() {
    List<PlayerState> players = List.of(
        human(p1Id, 1, "alice", 6, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p2Id, 2, "CPU1", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p3Id, 3, "CPU2", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p4Id, 4, "CPU3", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0));
    gameRepository.insert(new GameState(
        gameId, GameStatus.PLAYING, 1, 1, List.of(p1Id, p2Id, p3Id, p4Id), players, 0));

    // 出目4 (6->10 交流マス), CPU行動インデックス2 (PART_TIME), 交流乱数0.10 (<0.50で成功), 試験未使用
    TurnService service = newFixedTurnService(4, 2, 0.10, 0.0);

    TurnExecutionResult result = service.executeTurn(gameId, "alice", MonthlyAction.STUDY, "req-1", 0);

    assertFalse(result.idempotentReplay());
    assertEquals(4, result.executedSteps().size());
    assertEquals(LandingEventType.EVENT, result.executedSteps().get(0).landingEventType());
    assertTrue(result.executedSteps().get(0).exchangeSucceeded());

    GameState saved = result.gameState();
    assertEquals(GameStatus.PLAYING, saved.status());
    assertEquals(2, saved.month());
    assertEquals(1, saved.currentPlayerNumber());
    assertEquals(1L, saved.version());

    PlayerState aliceAfter = saved.players().get(0);
    assertEquals(10, aliceAfter.squareId());
    assertEquals(60, aliceAfter.academic());
    assertEquals(1, aliceAfter.connections());

    PlayerState cpu1After = saved.players().get(1);
    assertEquals(5, cpu1After.squareId());
    // マス5はハプニングマス（#64）。乱数0.10で「急にすべてを理解した」（学力+15）を引く: 50 - 2 + 15
    assertEquals(63, cpu1After.academic());
    assertEquals(30000, cpu1After.money());
  }

  @Test
  @DisplayName("AC1: サークル入部時の部費徴収・不足時拒否・学力上限100丸めが仕様どおりに動作する")
  void circleActionAndAcademicCapBehaveAccordingToRules() {
    List<PlayerState> players = List.of(
        human(p1Id, 1, "alice", 1, 0, 95, 2, 2000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        human(p2Id, 2, "bob", 1, 0, 50, 0, 5000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p3Id, 3, "CPU2", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p4Id, 4, "CPU3", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0));
    gameRepository.insert(new GameState(
        gameId, GameStatus.PLAYING, 1, 1, List.of(p1Id, p2Id, p3Id, p4Id), players, 0));

    TurnService service = newFixedTurnService(2, 0, 0.90, 0.0);

    // alice は所持金2000 (<3000) のため入部失敗・人脈据え置き・忘却-2
    TurnExecutionResult r1 = service.executeTurn(gameId, "alice", MonthlyAction.CIRCLE, "req-circle-fail", 0);
    assertTrue(r1.executedSteps().get(0).circleRejected());
    PlayerState aliceAfter = r1.gameState().players().get(0);
    assertFalse(aliceAfter.circleMember());
    assertEquals(2000, aliceAfter.money());
    assertEquals(2, aliceAfter.connections());
    // マス3は神講義（#65）。勉強していないので学力+3: 95 - 2 + 3
    assertEquals(96, aliceAfter.academic());
    assertEquals(2, r1.gameState().currentPlayerNumber());

    // bob は所持金5000 で入部成功 (-3000円, 人脈+1)、その後 CPU2, CPU3 が連続実行されて月2の alice に戻る
    TurnExecutionResult r2 = service.executeTurn(gameId, "bob", MonthlyAction.CIRCLE, "req-circle-ok", 1);
    assertFalse(r2.executedSteps().get(0).circleRejected());
    PlayerState bobAfter = r2.gameState().players().get(1);
    assertTrue(bobAfter.circleMember());
    assertEquals(2000, bobAfter.money());
    assertEquals(1, bobAfter.connections());
    assertEquals(3, r2.executedSteps().size());
    assertEquals(2, r2.gameState().month());
    assertEquals(1, r2.gameState().currentPlayerNumber());

    // 月2の alice (学力93) が STUDY (+10) を選ぶと上限100に丸められる
    TurnExecutionResult r3 = service.executeTurn(gameId, "alice", MonthlyAction.STUDY, "req-study-cap", 2);
    assertEquals(100, r3.gameState().players().get(0).academic());
  }

  @Test
  @DisplayName("AC2: 6か月目の全未卒業者手番終了時に半期決算・卒業・留年が1回実行される")
  void semesterExamRunsOnceAtEndOfMonth6AndHandlesGraduationAndRemedial() {
    // p1: ゴール済み120単位 (合格で136->卒業), p2: ゴール済み100単位 (合格しても116<124->留年),
    // p3(CPU): 未到達120単位 (合格しても未到達のため留年せず在学中), p4(CPU): 既に卒業済み (スキップ)
    PlayerState p4Graduated = new PlayerState(p4Id, 4, null, "CPU卒業", 100, 130, 50, 5, 10000,
        true, false, EnrollmentStatus.GRADUATED, 0, true, 1, 1, false, 1);
    List<PlayerState> players = List.of(
        human(p1Id, 1, "alice", 100, 120, 50, 5, 10000, false, EnrollmentStatus.ENROLLED, 0, true, 5),
        cpu(p2Id, 2, "CPU留年", 100, 100, 50, 5, 10000, false, EnrollmentStatus.ENROLLED, 0, true, 5),
        human(p3Id, 3, "bob", 20, 120, 50, 5, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        p4Graduated);
    gameRepository.insert(new GameState(
        gameId, GameStatus.PLAYING, 6, 1, List.of(p1Id, p2Id, p3Id, p4Id), players, 0));

    // fixedExamRoll=0.0 -> 全8科目合格 (+16単位)
    TurnService service = newFixedTurnService(3, 0, 0.90, 0.0);

    // 1. alice の手番後、CPU留年(p2)が自動実行されて bob(p3) で停止する
    TurnExecutionResult step1 = service.executeTurn(gameId, "alice", MonthlyAction.STUDY, "req-sem6-a", 0);
    assertFalse(step1.semesterAssessed());
    assertEquals(3, step1.gameState().currentPlayerNumber());
    assertEquals(6, step1.gameState().month());

    // 2. bob(p3) が6か月目最後の手番を実行し、半期決算が1回実施される
    TurnExecutionResult result = service.executeTurn(gameId, "bob", MonthlyAction.STUDY, "req-sem6-b", 1);

    assertTrue(result.semesterAssessed());
    assertEquals(6, result.assessedMonth());
    // 未卒業3人 × 8科目 = 24件の決算レコード
    assertEquals(24, result.assessmentRecords().size());
    List<AssessmentRecord> savedAssessments = gameRepository.findAssessmentResults(gameId, 6);
    assertEquals(24, savedAssessments.size());

    GameState saved = result.gameState();
    // 累計卒業者は p4(既卒) + p1(新規) = 2人 (<3) のため PLAYING 継続し月7へ
    // 月7開始時は未卒業先頭の p2(CPU留年) が自動実行され、次の人間 p3(bob) の手番で停止する
    assertEquals(GameStatus.PLAYING, saved.status());
    assertEquals(7, saved.month());
    assertEquals(3, saved.currentPlayerNumber());
    assertEquals(List.of(6), result.assessedMonths());
    // 半期決算メッセージが月7のCPU留年手番より前（時系列順）に含まれていることを確認
    int examMsgIdx = result.summaryMessage().indexOf("6か月目の半期決算を実施しました");
    int cpuMonth7Idx = result.summaryMessage().indexOf("CPU留年:");
    assertTrue(examMsgIdx >= 0 && cpuMonth7Idx > examMsgIdx,
        "時系列が不正です: " + result.summaryMessage());

    PlayerState p1After = saved.players().get(0);
    assertEquals(EnrollmentStatus.GRADUATED, p1After.enrollmentStatus());
    assertEquals(2, p1After.graduationRank());
    assertEquals(136, p1After.credits());
    assertEquals(6, p1After.lastAssessmentMonth());

    PlayerState p2After = saved.players().get(1);
    assertEquals(EnrollmentStatus.REMEDIAL, p2After.enrollmentStatus());
    assertEquals(1, p2After.repeatYears());
    assertEquals(116, p2After.credits());
    assertEquals(6, p2After.lastAssessmentMonth());
    // 留年周回 (100 -> 91 -> 92 -> 93) で月7の1手番を進めている
    assertEquals(93, p2After.squareId());

    PlayerState p3After = saved.players().get(2);
    assertEquals(EnrollmentStatus.ENROLLED, p3After.enrollmentStatus());
    assertEquals(0, p3After.repeatYears());
    assertEquals(136, p3After.credits());
    assertEquals(6, p3After.lastAssessmentMonth());
  }

  @Test
  @DisplayName("AC2: 累計卒業者が3人以上に達した半期決算でFINISHED・worst確定・順位タイブレーク・月保持が行われる")
  void finishGameAtThreeGraduatesWithTiebreakersAndWorst() {
    // 4人とも人間にして最後の1人の手番完了時に同時卒業タイブレークを厳密に検証する
    // turnOrder は p4, p1, p2, p3 の順とする
    // p1(110->126, repeat=0), p2(110->126, repeat=0), p3(90->106<124 留年->worst), p4(112->128, repeat=0)
    List<PlayerState> players = List.of(
        human(p1Id, 1, "alice", 100, 110, 50, 5, 10000, false, EnrollmentStatus.ENROLLED, 0, true, 4),
        human(p2Id, 2, "bob", 100, 110, 50, 5, 10000, false, EnrollmentStatus.ENROLLED, 0, true, 4),
        human(p3Id, 3, "carol", 100, 90, 50, 5, 10000, false, EnrollmentStatus.ENROLLED, 0, true, 4),
        human(p4Id, 4, "dave", 100, 112, 50, 5, 10000, false, EnrollmentStatus.ENROLLED, 0, true, 4));
    gameRepository.insert(new GameState(
        gameId, GameStatus.PLAYING, 12, 3, List.of(p4Id, p1Id, p2Id, p3Id), players, 0));

    // 手番順最終の p3(carol) が12か月目の行動を完了する。試験は全8科目合格 (+16単位)
    TurnService service = newFixedTurnService(2, 0, 0.90, 0.0);
    TurnExecutionResult result = service.executeTurn(gameId, "carol", MonthlyAction.STUDY, "req-finish", 0);

    GameState saved = result.gameState();
    assertEquals(GameStatus.FINISHED, saved.status());
    assertEquals(12, saved.month());
    assertEquals(0, saved.currentPlayerNumber());

    // 順位: dave(128単位)=1位, alice(126単位・turnOrder順先)=2位, bob(126単位・turnOrder順後)=3位, carol=未卒業ワースト
    PlayerState alice = saved.players().get(0);
    PlayerState bob = saved.players().get(1);
    PlayerState carol = saved.players().get(2);
    PlayerState dave = saved.players().get(3);

    assertEquals(1, dave.graduationRank());
    assertEquals(2, alice.graduationRank());
    assertEquals(3, bob.graduationRank());
    assertEquals(EnrollmentStatus.REMEDIAL, carol.enrollmentStatus());
    assertEquals(0, carol.graduationRank());
    assertTrue(carol.worst());
    assertFalse(alice.worst());
  }

  @Test
  @DisplayName("AC2: 月12から月13への年度替わりで年部費3000円徴収と支払い不能時の退部が行われる")
  void annualFeeCollectedOnceOnTransitionFromMonth12To13() {
    List<PlayerState> players = List.of(
        human(p1Id, 1, "alice", 1, 0, 50, 2, 5000, true, EnrollmentStatus.ENROLLED, 0, false, 0),
        human(p2Id, 2, "bob", 1, 0, 50, 3, 2000, true, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p3Id, 3, "CPU2", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p4Id, 4, "CPU3", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0));
    gameRepository.insert(new GameState(
        gameId, GameStatus.PLAYING, 12, 2, List.of(p1Id, p2Id, p3Id, p4Id), players, 0));

    // bob(p2) の後に CPU2, CPU3 が STUDY(0) で終わり、12->13 で年部費処理が発生し alice に戻る
    TurnService service = newFixedTurnService(2, 0, 0.90, 0.99);
    TurnExecutionResult result = service.executeTurn(gameId, "bob", MonthlyAction.STUDY, "req-year2", 0);

    GameState saved = result.gameState();
    assertEquals(13, saved.month());
    assertEquals(1, saved.currentPlayerNumber());

    // alice: 5000 -> 2000 (部費支払い・継続)
    assertEquals(2000, saved.players().get(0).money());
    assertTrue(saved.players().get(0).circleMember());

    // bob: 2000 (<3000) -> 徴収せず退部・人脈3維持
    assertEquals(2000, saved.players().get(1).money());
    assertFalse(saved.players().get(1).circleMember());
    assertEquals(3, saved.players().get(1).connections());
  }

  @Test
  @DisplayName("AC4: requestId再送はversion不一致でも冪等成功し、別アクション再利用・不正操作は拒否される")
  void idempotencyAndAuthorizationAndConflictRules() {
    List<PlayerState> players = List.of(
        human(p1Id, 1, "alice", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        human(p2Id, 2, "bob", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p3Id, 3, "CPU2", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p4Id, 4, "CPU3", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0));
    gameRepository.insert(new GameState(
        gameId, GameStatus.PLAYING, 1, 1, List.of(p1Id, p2Id, p3Id, p4Id), players, 0));

    TurnService service = newFixedTurnService(3, 0, 0.90, 0.0);

    // 部外者は 403
    ResponseStatusException outsiderEx = assertThrows(ResponseStatusException.class,
        () -> service.executeTurn(gameId, "outsider", MonthlyAction.STUDY, "req-out", 0));
    assertEquals(HttpStatus.FORBIDDEN, outsiderEx.getStatusCode());

    // 手番外の人間(bob)は 409
    ResponseStatusException notTurnEx = assertThrows(ResponseStatusException.class,
        () -> service.executeTurn(gameId, "bob", MonthlyAction.STUDY, "req-wrong-turn", 0));
    assertEquals(HttpStatus.CONFLICT, notTurnEx.getStatusCode());

    // 古い version ではなく不正 version(99) は 409
    ResponseStatusException staleVerEx = assertThrows(ResponseStatusException.class,
        () -> service.executeTurn(gameId, "alice", MonthlyAction.STUDY, "req-bad-ver", 99));
    assertEquals(HttpStatus.CONFLICT, staleVerEx.getStatusCode());

    // 正常実行 (version 0 -> 1)
    TurnExecutionResult first = service.executeTurn(gameId, "alice", MonthlyAction.PART_TIME, "req-idem", 0);
    assertFalse(first.idempotentReplay());
    // マス4は面倒な飲み会（#65）。サークルに参加していないので-5,000円: 10,000 + 20,000 - 5,000
    assertEquals(25000, first.gameState().players().get(0).money());
    assertEquals(1L, first.gameState().version());

    // 同じ requestId + 同じ action なら古い version=0 のままでも冪等返却し、所持金やversionを増やさない
    TurnExecutionResult replay = service.executeTurn(gameId, "alice", MonthlyAction.PART_TIME, "req-idem", 0);
    assertTrue(replay.idempotentReplay());
    assertEquals(25000, replay.gameState().players().get(0).money());
    assertEquals(1L, replay.gameState().version());

    // 同じ requestId を別の action や別のユーザーで再利用すると 409
    ResponseStatusException diffActionEx = assertThrows(ResponseStatusException.class,
        () -> service.executeTurn(gameId, "alice", MonthlyAction.STUDY, "req-idem", 1));
    assertEquals(HttpStatus.CONFLICT, diffActionEx.getStatusCode());

    ResponseStatusException diffUserEx = assertThrows(ResponseStatusException.class,
        () -> service.executeTurn(gameId, "bob", MonthlyAction.PART_TIME, "req-idem", 1));
    assertEquals(HttpStatus.CONFLICT, diffUserEx.getStatusCode());
  }

    @Test
    @DisplayName("Issue #57 AC1: 初回履歴確認後に先行保存された同一requestIdを冪等リプレイする")
    void concurrentReplayIsResolvedBeforeUpdatedTurnValidation() throws Exception {
        List<PlayerState> players = List.of(
                human(p1Id, 1, "alice", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
                human(p2Id, 2, "bob", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
                cpu(p3Id, 3, "CPU2", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
                cpu(p4Id, 4, "CPU3", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0));
        gameRepository.insert(new GameState(
                gameId, GameStatus.PLAYING, 1, 1, List.of(p1Id, p2Id, p3Id, p4Id), players, 0));

        String requestId = "req-concurrent-fixed-order";
        CoordinatedGameRepository coordinatedRepository = new CoordinatedGameRepository(
                jdbcTemplate, gameRepository, requestId);
        TurnService service = newFixedTurnService(coordinatedRepository, 2, 0, 0.90, 0.0);

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<TurnExecutionResult> delayedReplay = executor.submit(
                    () -> service.executeTurn(gameId, "alice", MonthlyAction.PART_TIME, requestId, 0));
            try {
                assertTrue(coordinatedRepository.firstLookupPaused.await(5, TimeUnit.SECONDS),
                        "後続リクエストが初回履歴確認後に停止すること");

                Future<TurnExecutionResult> firstExecution = executor.submit(
                        () -> service.executeTurn(gameId, "alice", MonthlyAction.PART_TIME, requestId, 0));
                TurnExecutionResult executed = firstExecution.get(5, TimeUnit.SECONDS);
                assertFalse(executed.idempotentReplay());
                assertTrue(coordinatedRepository.firstUpdateCommitted.await(5, TimeUnit.SECONDS),
                        "先行リクエストの保存が完了すること");
            } finally {
                coordinatedRepository.releaseFirstLookup.countDown();
            }

            TurnExecutionResult replayed = delayedReplay.get(5, TimeUnit.SECONDS);
            assertTrue(replayed.idempotentReplay());
            assertEquals(1, coordinatedRepository.successfulUpdates.get());

            GameState saved = gameRepository.findById(gameId).orElseThrow();
            assertEquals(1L, saved.version());
            assertEquals(30000, saved.players().getFirst().money());

            UUID otherGameId = UUID.randomUUID();
            List<UUID> otherPlayerIds = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
            List<PlayerState> otherPlayers = List.of(
                    human(otherPlayerIds.get(0), 1, "alice", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
                    human(otherPlayerIds.get(1), 2, "bob", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
                    cpu(otherPlayerIds.get(2), 3, "CPU2", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
                    cpu(otherPlayerIds.get(3), 4, "CPU3", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0));
            gameRepository.insert(new GameState(otherGameId, GameStatus.PLAYING, 1, 1,
                    otherPlayerIds, otherPlayers, 0));
            ResponseStatusException differentEndpoint = assertThrows(ResponseStatusException.class,
                    () -> service.executeTurn(otherGameId, "alice", MonthlyAction.PART_TIME, requestId, 0));
            assertEquals(HttpStatus.CONFLICT, differentEndpoint.getStatusCode());
            assertEquals(0L, gameRepository.findById(otherGameId).orElseThrow().version());
        }
    }

    private static final class CoordinatedGameRepository extends GameRepository {
        private final GameRepository delegate;
        private final String coordinatedRequestId;
        private final AtomicInteger requestLookups = new AtomicInteger();
        private final AtomicInteger successfulUpdates = new AtomicInteger();
        private final CountDownLatch firstLookupPaused = new CountDownLatch(1);
        private final CountDownLatch releaseFirstLookup = new CountDownLatch(1);
        private final CountDownLatch firstUpdateCommitted = new CountDownLatch(1);

        CoordinatedGameRepository(JdbcTemplate jdbcTemplate, GameRepository delegate, String requestId) {
            super(jdbcTemplate);
            this.delegate = delegate;
            this.coordinatedRequestId = requestId;
        }

        @Override
        public Optional<GameRepository.RequestRecord> findRequest(String requestId) {
            Optional<GameRepository.RequestRecord> existing = delegate.findRequest(requestId);
            if (coordinatedRequestId.equals(requestId) && requestLookups.incrementAndGet() == 1) {
                firstLookupPaused.countDown();
                try {
                    if (!releaseFirstLookup.await(5, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("初回履歴確認の同期がタイムアウトしました");
                    }
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("初回履歴確認の同期が中断されました", exception);
                }
            }
            return existing;
        }

        @Override
        public Optional<GameState> findById(UUID gameId) {
            return delegate.findById(gameId);
        }

        @Override
        public boolean update(GameState next, long expectedVersion, List<AssessmentRecord> assessments,
                GameRepository.RequestRecord request) {
            boolean updated = delegate.update(next, expectedVersion, assessments, request);
            if (updated && request != null && coordinatedRequestId.equals(request.requestId())) {
                successfulUpdates.incrementAndGet();
                firstUpdateCommitted.countDown();
            }
            return updated;
        }
    }

  @Test
  @DisplayName("AC1/AC4/AC5: MockMvcでGET /games/{gameId}とPOST /games/{gameId}/turnsのPRG・再送冪等・認証を確認する")
  void mockMvcBoardGetAndPostTurnPrgFlow() throws Exception {
    List<PlayerState> players = List.of(
        human(p1Id, 1, "alice", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p2Id, 2, "CPU1", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p3Id, 3, "CPU2", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p4Id, 4, "CPU3", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0));
    gameRepository.insert(new GameState(
        gameId, GameStatus.PLAYING, 1, 1, List.of(p1Id, p2Id, p3Id, p4Id), players, 0));

    // 未ログインは 401、部外者は 403、存在しないIDは 404
    mockMvc.perform(get("/games/" + gameId))
        .andExpect(status().isUnauthorized());
    mockMvc.perform(get("/games/" + gameId).principal(principal("outsider")))
        .andExpect(status().isForbidden());
    mockMvc.perform(get("/games/" + UUID.randomUUID()).principal(principal("alice")))
        .andExpect(status().isNotFound());

    // 盤面取得で requestId と version がフォームに埋め込まれる
    MvcResult getResult = mockMvc.perform(get("/games/" + gameId).principal(principal("alice")))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("あなたの手番です")))
        .andExpect(content().string(containsString("name=\"requestId\"")))
        .andExpect(content().string(containsString("name=\"version\" value=\"0\"")))
        .andReturn();

    String html = getResult.getResponse().getContentAsString();
    String requestId = extractGroup(REQUEST_ID_PATTERN, html);
    String version = extractGroup(VERSION_PATTERN, html);
    assertNotNull(requestId);
    assertEquals("0", version);

    // 不正なactionは 400
    mockMvc.perform(post("/games/" + gameId + "/turns")
            .principal(principal("alice"))
            .param("action", "INVALID")
            .param("requestId", "bad-act")
            .param("version", "0"))
        .andExpect(status().isBadRequest());

    // 正常送信は PRG でリダイレクトし、全CPU手番も進んで月2・version 1 になる
    MvcResult postResult = mockMvc.perform(post("/games/" + gameId + "/turns")
            .principal(principal("alice"))
            .param("action", "PART_TIME")
            .param("requestId", requestId)
            .param("version", version))
        .andExpect(status().is3xxRedirection())
        .andExpect(redirectedUrl("/games/" + gameId))
        .andReturn();

    assertNotNull(postResult.getFlashMap().get("turnMessage"));
    GameState afterFirstPost = gameRepository.findById(gameId).orElseThrow();
    assertEquals(2, afterFirstPost.month());
    assertEquals(1L, afterFirstPost.version());
    // 出目は本物の乱数のため、止まったマス（#64 ハプニング、#65 良い・悪いマス）で所持金が変わりうる。
    // ここでは二重送信で所持金が変わらないことだけを確かめる
    int moneyAfterFirstPost = afterFirstPost.players().get(0).money();

    // 同じ requestId + 古い version で二重送信しても 302 リダイレクトされ、状態は二重進行しない
    mockMvc.perform(post("/games/" + gameId + "/turns")
            .principal(principal("alice"))
            .param("action", "PART_TIME")
            .param("requestId", requestId)
            .param("version", version))
        .andExpect(status().is3xxRedirection())
        .andExpect(redirectedUrl("/games/" + gameId));

    GameState afterDuplicatePost = gameRepository.findById(gameId).orElseThrow();
    assertEquals(2, afterDuplicatePost.month());
    assertEquals(1L, afterDuplicatePost.version());
    assertEquals(moneyAfterFirstPost, afterDuplicatePost.players().get(0).money());

    // 既存 /game プレビューも引き続き 200 OK
    mockMvc.perform(get("/game"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("大学すごろく")));
  }

  @Test
  @DisplayName("AC2: すでに当月の半期判定が完了している参加者は単位を再加算・重複保存しない")
  void skipsAlreadyAssessedPlayerInSemesterExam() {
    // p1(alice) は既に6か月目の半期判定済み (lastAssessmentMonth=6) とし、p2(bob) のみ未判定とする
    PlayerState p1Assessed = new PlayerState(p1Id, 1, "alice", "alice表示", 100, 110, 50, 5, 10000,
        false, false, EnrollmentStatus.ENROLLED, 0, true, 5, 0, false, 6);
    List<PlayerState> players = List.of(
        p1Assessed,
        human(p2Id, 2, "bob", 20, 50, 50, 5, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        new PlayerState(p3Id, 3, null, "CPU既卒1", 100, 130, 50, 5, 10000,
            true, false, EnrollmentStatus.GRADUATED, 0, true, 1, 1, false, 1),
        new PlayerState(p4Id, 4, null, "CPU既卒2", 100, 130, 50, 5, 10000,
            true, false, EnrollmentStatus.GRADUATED, 0, true, 1, 2, false, 1));
    gameRepository.insert(new GameState(
        gameId, GameStatus.PLAYING, 6, 2, List.of(p1Id, p2Id, p3Id, p4Id), players, 0));

    TurnService service = newFixedTurnService(2, 0, 0.90, 0.0);
    TurnExecutionResult result = service.executeTurn(gameId, "bob", MonthlyAction.STUDY, "req-skip-assessed", 0);

    assertTrue(result.semesterAssessed());
    assertEquals(8, result.assessmentRecords().size());
    assertTrue(result.assessmentRecords().stream().allMatch(r -> r.participantId().equals(p2Id)));
    // p1 は単位110のまま二重加算されない、p2 は +16 で 66単位
    assertEquals(110, result.gameState().players().get(0).credits());
    assertEquals(66, result.gameState().players().get(1).credits());
  }

  @Test
  @DisplayName("AC2/AC3: 人間1人が先に卒業した後、残りCPU3人が複数半期を連続実行してFINISHEDまで完走する")
  void humanGraduatesFirstAndRemainingCpusContinueAcrossMultipleSemestersToFinish() {
    // 6か月目: alice(120->136で1位卒業), CPU1(100->116で留年), CPU2(100->116で留年), CPU3(80->96で留年)
    // 12か月目: CPU1(116->132で2位卒業), CPU2(116->132で3位卒業), CPU3(96->112で未卒業ワースト) -> FINISHED
    List<PlayerState> players = List.of(
        human(p1Id, 1, "alice", 100, 120, 50, 5, 10000, false, EnrollmentStatus.ENROLLED, 0, true, 5),
        cpu(p2Id, 2, "CPU1", 100, 100, 50, 5, 10000, false, EnrollmentStatus.ENROLLED, 0, true, 5),
        cpu(p3Id, 3, "CPU2", 100, 100, 50, 5, 10000, false, EnrollmentStatus.ENROLLED, 0, true, 5),
        cpu(p4Id, 4, "CPU3", 100, 80, 50, 5, 10000, false, EnrollmentStatus.ENROLLED, 0, true, 5));
    gameRepository.insert(new GameState(
        gameId, GameStatus.PLAYING, 6, 1, List.of(p1Id, p2Id, p3Id, p4Id), players, 0));

    TurnService service = newFixedTurnService(2, 0, 0.90, 0.0);
    TurnExecutionResult result = service.executeTurn(gameId, "alice", MonthlyAction.STUDY, "req-cpu-marathon", 0);

    assertTrue(result.semesterAssessed());
    assertEquals(12, result.assessedMonth());
    assertEquals(List.of(6, 12), result.assessedMonths());
    // 6か月目: 4人×8=32件 + 12か月目: 3人×8=24件 = 56件
    assertEquals(56, result.assessmentRecords().size());
    assertEquals(32, gameRepository.findAssessmentResults(gameId, 6).size());
    assertEquals(24, gameRepository.findAssessmentResults(gameId, 12).size());

    GameState saved = result.gameState();
    assertEquals(GameStatus.FINISHED, saved.status());
    assertEquals(12, saved.month());
    assertEquals(0, saved.currentPlayerNumber());
    assertEquals(1, saved.players().get(0).graduationRank());
    assertEquals(2, saved.players().get(1).graduationRank());
    assertEquals(3, saved.players().get(2).graduationRank());
    assertTrue(saved.players().get(3).worst());
    assertEquals(0, saved.players().get(3).graduationRank());
    assertTrue(result.summaryMessage().contains("省略"));
    assertTrue(result.summaryMessage().contains("試合終了"));
  }

  @Test
  @DisplayName("AC1/AC4: requestId上限・空白正規化・状態/CPU手番ガード・交流成功率境界・留年中交流不発を検証する")
  void requestIdValidationAndStatusGuardsAndExchangeRateBounds() {
    TurnService service = newFixedTurnService(3, 0, 0.0, 0.0);

    // 交流成功率境界: 0->50%, 1->55%, 9->95%, 10+・MAX_VALUE->95%, 負数は例外
    assertEquals(0.50, service.exchangeSuccessRate(0), 1e-9);
    assertEquals(0.55, service.exchangeSuccessRate(1), 1e-9);
    assertEquals(0.95, service.exchangeSuccessRate(9), 1e-9);
    assertEquals(0.95, service.exchangeSuccessRate(10), 1e-9);
    assertEquals(0.95, service.exchangeSuccessRate(Integer.MAX_VALUE), 1e-9);
    assertThrows(IllegalArgumentException.class, () -> service.exchangeSuccessRate(-1));

    // requestId 128文字超は 400
    String overlongId = "a".repeat(TurnService.MAX_REQUEST_ID_LENGTH + 1);
    ResponseStatusException overlongEx = assertThrows(ResponseStatusException.class,
        () -> service.executeTurn(gameId, "alice", MonthlyAction.STUDY, overlongId, 0));
    assertEquals(HttpStatus.BAD_REQUEST, overlongEx.getStatusCode());

    // WAITING 状態は 409
    List<PlayerState> waitingPlayers = List.of(
        human(p1Id, 1, "alice", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p2Id, 2, "CPU1", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p3Id, 3, "CPU2", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p4Id, 4, "CPU3", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0));
    gameRepository.insert(new GameState(
        gameId, GameStatus.WAITING, 1, 0, List.of(p1Id, p2Id, p3Id, p4Id), waitingPlayers, 0));
    ResponseStatusException waitingEx = assertThrows(ResponseStatusException.class,
        () -> service.executeTurn(gameId, "alice", MonthlyAction.STUDY, "req-waiting", 0));
    assertEquals(HttpStatus.CONFLICT, waitingEx.getStatusCode());

    // CPU手番への直接操作は 403
    UUID cpuTurnGameId = UUID.randomUUID();
    gameRepository.insert(new GameState(
        cpuTurnGameId, GameStatus.PLAYING, 1, 2, List.of(p1Id, p2Id, p3Id, p4Id), waitingPlayers, 0));
    ResponseStatusException cpuTurnEx = assertThrows(ResponseStatusException.class,
        () -> service.executeTurn(cpuTurnGameId, "alice", MonthlyAction.STUDY, "req-cpu-turn", 0));
    assertEquals(HttpStatus.FORBIDDEN, cpuTurnEx.getStatusCode());

    // 留年中 (REMEDIAL) は移動しても交流イベントが発生せず人脈が増えない + requestId の前後空白が正規化される
    UUID remedialGameId = UUID.randomUUID();
    List<PlayerState> remedialPlayers = List.of(
        human(p1Id, 1, "alice", 92, 100, 50, 2, 10000, false, EnrollmentStatus.REMEDIAL, 1, true, 5),
        human(p2Id, 2, "bob", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p3Id, 3, "CPU2", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p4Id, 4, "CPU3", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0));
    gameRepository.insert(new GameState(
        remedialGameId, GameStatus.PLAYING, 7, 1, List.of(p1Id, p2Id, p3Id, p4Id), remedialPlayers, 0));

    TurnExecutionResult first = service.executeTurn(
        remedialGameId, "alice", MonthlyAction.STUDY, "  req-trim-1  ", 0);
    assertFalse(first.idempotentReplay());
    // 92 → 95 はハプニングマス（#64、留年中も起きる）。交流イベントは起きない
    assertEquals(LandingEventType.HAPPENING, first.executedSteps().get(0).landingEventType());
    assertFalse(first.executedSteps().get(0).exchangeSucceeded());
    assertEquals(2, first.gameState().players().get(0).connections());

    TurnExecutionResult trimmedReplay = service.executeTurn(
        remedialGameId, "alice", MonthlyAction.STUDY, "req-trim-1", 0);
    assertTrue(trimmedReplay.idempotentReplay());
    assertEquals(1L, trimmedReplay.gameState().version());
  }

  @Test
  @DisplayName("AC4: 同一versionへの同時送信で、同requestIdは冪等成功・別requestIdは1件のみ成功し他は409になる")
  void concurrentSubmissionsWithSameVersionHandleIdempotencyAndConflict() throws Exception {
    List<PlayerState> players = List.of(
        human(p1Id, 1, "alice", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        human(p2Id, 2, "bob", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p3Id, 3, "CPU2", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p4Id, 4, "CPU3", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0));
    gameRepository.insert(new GameState(
        gameId, GameStatus.PLAYING, 1, 1, List.of(p1Id, p2Id, p3Id, p4Id), players, 0));

    TurnService service = newFixedTurnService(2, 0, 0.90, 0.0);

    try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
      // 1. 同一 requestId・同一 version で同時二重送信 -> 両方成功（うち1件が冪等リプレイ）、状態は1回だけ更新
      CountDownLatch startSame = new CountDownLatch(1);
      Future<TurnExecutionResult> f1 = executor.submit(() -> {
        startSame.await(5, TimeUnit.SECONDS);
        return service.executeTurn(gameId, "alice", MonthlyAction.PART_TIME, "req-concurrent-same", 0);
      });
      Future<TurnExecutionResult> f2 = executor.submit(() -> {
        startSame.await(5, TimeUnit.SECONDS);
        return service.executeTurn(gameId, "alice", MonthlyAction.PART_TIME, "req-concurrent-same", 0);
      });
      startSame.countDown();

      TurnExecutionResult r1 = f1.get(5, TimeUnit.SECONDS);
      TurnExecutionResult r2 = f2.get(5, TimeUnit.SECONDS);
      assertTrue(r1.idempotentReplay() ^ r2.idempotentReplay(), "片方のみ冪等リプレイになること");
      GameState afterSame = gameRepository.findById(gameId).orElseThrow();
      assertEquals(1L, afterSame.version());
      assertEquals(30000, afterSame.players().get(0).money());

      // 2. 異なる requestId・同一 version=1 (bobの手番) で同時送信 -> 1件成功、もう1件は409 Conflict
      CountDownLatch startDiff = new CountDownLatch(1);
      Future<Object> d1 = executor.submit(() -> {
        startDiff.await(5, TimeUnit.SECONDS);
        try {
          return service.executeTurn(gameId, "bob", MonthlyAction.PART_TIME, "req-concurrent-diff-1", 1);
        } catch (ResponseStatusException ex) {
          return ex;
        }
      });
      Future<Object> d2 = executor.submit(() -> {
        startDiff.await(5, TimeUnit.SECONDS);
        try {
          return service.executeTurn(gameId, "bob", MonthlyAction.PART_TIME, "req-concurrent-diff-2", 1);
        } catch (ResponseStatusException ex) {
          return ex;
        }
      });
      startDiff.countDown();

      Object o1 = d1.get(5, TimeUnit.SECONDS);
      Object o2 = d2.get(5, TimeUnit.SECONDS);
      int successCount = (o1 instanceof TurnExecutionResult ? 1 : 0) + (o2 instanceof TurnExecutionResult ? 1 : 0);
      int conflictCount = (o1 instanceof ResponseStatusException e1 && e1.getStatusCode() == HttpStatus.CONFLICT ? 1 : 0)
          + (o2 instanceof ResponseStatusException e2 && e2.getStatusCode() == HttpStatus.CONFLICT ? 1 : 0);
      assertEquals(1, successCount);
      assertEquals(1, conflictCount);
      assertEquals(2L, gameRepository.findById(gameId).orElseThrow().version());
    }
  }

  @Test
  @DisplayName("AC5: WAITING/FINISHED画面の表示文言と128文字超requestIdの400拒否を確認する")
  void mockMvcWaitingAndFinishedScreensDisplayProperLabelsAndRejectOverlongRequestId() throws Exception {
    List<PlayerState> waitingPlayers = List.of(
        human(p1Id, 1, "alice", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p2Id, 2, "CPU1", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p3Id, 3, "CPU2", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p4Id, 4, "CPU3", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0));
    gameRepository.insert(new GameState(
        gameId, GameStatus.WAITING, 1, 0, List.of(p1Id, p2Id, p3Id, p4Id), waitingPlayers, 0));

    mockMvc.perform(get("/games/" + gameId).principal(principal("alice")))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("開始待機中")))
        .andExpect(content().string(containsString("この試合はまだ開始されていません")))
        .andExpect(content().string(not(containsString("試合終了 の手番"))));

    // 129文字の requestId は 400
    mockMvc.perform(post("/games/" + gameId + "/turns")
            .principal(principal("alice"))
            .param("action", "STUDY")
            .param("requestId", "x".repeat(TurnService.MAX_REQUEST_ID_LENGTH + 1))
            .param("version", "0"))
        .andExpect(status().isBadRequest());

    // FINISHED 画面でも「試合終了 の手番」にならず、結果画面リンクが出る
    UUID finishedGameId = UUID.randomUUID();
    List<PlayerState> finishedPlayers = List.of(
        new PlayerState(p1Id, 1, "alice", "alice表示", 100, 130, 50, 5, 10000,
            false, false, EnrollmentStatus.GRADUATED, 0, true, 5, 1, false, 6),
        new PlayerState(p2Id, 2, null, "CPU1", 100, 128, 50, 5, 10000,
            true, false, EnrollmentStatus.GRADUATED, 0, true, 5, 2, false, 6),
        new PlayerState(p3Id, 3, null, "CPU2", 100, 126, 50, 5, 10000,
            true, false, EnrollmentStatus.GRADUATED, 0, true, 5, 3, false, 6),
        new PlayerState(p4Id, 4, null, "CPU3", 95, 110, 50, 5, 10000,
            true, false, EnrollmentStatus.REMEDIAL, 1, true, 5, 0, true, 6));
    gameRepository.insert(new GameState(
        finishedGameId, GameStatus.FINISHED, 6, 0, List.of(p1Id, p2Id, p3Id, p4Id), finishedPlayers, 0));

    mockMvc.perform(get("/games/" + finishedGameId).principal(principal("alice")))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("試合が終了しました！")))
        .andExpect(content().string(containsString("/games/" + finishedGameId + "/result")))
        .andExpect(content().string(not(containsString("試合終了 の手番"))));
  }

  @Test
  @DisplayName("Issue #42 AC1: 2タブ競合・手番外・終了済み・別操作requestId再利用の409時に最新盤面とエラーメッセージを表示する")
  void mockMvcPostTurnConflictRendersLatestBoardWithErrorMessage() throws Exception {
    // 1. 2タブ競合（古い version で送信）: 409 のまま最新フォームを描画し、そのまま次の操作を続行できる
    List<PlayerState> singleHumanPlayers = List.of(
        human(p1Id, 1, "alice", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p2Id, 2, "CPU1", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p3Id, 3, "CPU2", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p4Id, 4, "CPU3", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0));
    gameRepository.insert(new GameState(
        gameId, GameStatus.PLAYING, 1, 1, List.of(p1Id, p2Id, p3Id, p4Id), singleHumanPlayers, 0));

    // タブ1から正常送信して month=2, version=1 に進める
    mockMvc.perform(post("/games/" + gameId + "/turns")
            .principal(principal("alice"))
            .param("action", "PART_TIME")
            .param("requestId", "req-tab-1")
            .param("version", "0"))
        .andExpect(status().is3xxRedirection())
        .andExpect(redirectedUrl("/games/" + gameId));
    // 出目は本物の乱数のため、所持金は止まったマスで変わりうる。以降は「変わらないこと」を確かめる
    int moneyAfterTab1 = gameRepository.findById(gameId).orElseThrow().players().get(0).money();

    // タブ2から古い version=0・別 requestId で送信 -> 409 を維持して最新盤面(version=1)とエラーを表示
    MvcResult staleConflict = mockMvc.perform(post("/games/" + gameId + "/turns")
            .principal(principal("alice"))
            .param("action", "STUDY")
            .param("requestId", "req-tab-2")
            .param("version", "0"))
        .andExpect(status().isConflict())
        .andExpect(view().name("game"))
        .andExpect(model().attribute("gameVersion", 1L))
        .andExpect(model().attribute("turnErrorMessage", "試合状態が更新されています。再読み込みしてください"))
        .andExpect(model().attributeDoesNotExist("turnMessage"))
        .andExpect(content().string(containsString("id=\"turn-error-message\"")))
        .andExpect(content().string(containsString("role=\"alert\"")))
        .andExpect(content().string(not(containsString("id=\"turn-message\""))))
        .andExpect(content().string(containsString("試合状態が更新されています。再読み込みしてください")))
        .andExpect(content().string(containsString("name=\"version\" value=\"1\"")))
        .andReturn();

    // 状態は変更されていない
    GameState afterStale = gameRepository.findById(gameId).orElseThrow();
    assertEquals(2, afterStale.month());
    assertEquals(1L, afterStale.version());
    assertEquals(moneyAfterTab1, afterStale.players().get(0).money());

    // 再描画された最新フォームの requestId / version=1 でそのまま操作を続行できる
    String conflictHtml = staleConflict.getResponse().getContentAsString();
    String refreshedRequestId = extractGroup(REQUEST_ID_PATTERN, conflictHtml);
    String refreshedVersion = extractGroup(VERSION_PATTERN, conflictHtml);
    assertEquals("1", refreshedVersion);
    mockMvc.perform(post("/games/" + gameId + "/turns")
            .principal(principal("alice"))
            .param("action", "STUDY")
            .param("requestId", refreshedRequestId)
            .param("version", refreshedVersion))
        .andExpect(status().is3xxRedirection())
        .andExpect(redirectedUrl("/games/" + gameId));
    assertEquals(2L, gameRepository.findById(gameId).orElseThrow().version());

    // 同じ requestId を別アクションで再利用した場合も 409 + 最新盤面表示となり、状態は変わらない
    mockMvc.perform(post("/games/" + gameId + "/turns")
            .principal(principal("alice"))
            .param("action", "CIRCLE")
            .param("requestId", "req-tab-1")
            .param("version", "2"))
        .andExpect(status().isConflict())
        .andExpect(view().name("game"))
        .andExpect(model().attributeDoesNotExist("turnMessage"))
        .andExpect(content().string(containsString("id=\"turn-error-message\"")))
        .andExpect(content().string(containsString("role=\"alert\"")))
        .andExpect(content().string(not(containsString("id=\"turn-message\""))))
        .andExpect(content().string(containsString("このリクエストIDは別の操作で既に使用されています")));
    assertEquals(2L, gameRepository.findById(gameId).orElseThrow().version());

    // 2. 他プレイヤー手番での送信 -> 409 でエラーメッセージと最新手番案内を表示し、操作フォームは非表示
    UUID twoHumanGameId = UUID.randomUUID();
    List<PlayerState> twoHumanPlayers = List.of(
        human(p1Id, 1, "alice", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        human(p2Id, 2, "bob", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p3Id, 3, "CPU2", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p4Id, 4, "CPU3", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0));
    gameRepository.insert(new GameState(
        twoHumanGameId, GameStatus.PLAYING, 1, 1, List.of(p1Id, p2Id, p3Id, p4Id), twoHumanPlayers, 0));

    mockMvc.perform(post("/games/" + twoHumanGameId + "/turns")
            .principal(principal("bob"))
            .param("action", "STUDY")
            .param("requestId", "req-wrong-turn-view")
            .param("version", "0"))
        .andExpect(status().isConflict())
        .andExpect(view().name("game"))
        .andExpect(model().attributeDoesNotExist("turnMessage"))
        .andExpect(content().string(containsString("id=\"turn-error-message\"")))
        .andExpect(content().string(containsString("role=\"alert\"")))
        .andExpect(content().string(not(containsString("id=\"turn-message\""))))
        .andExpect(content().string(containsString("現在は他の参加者の手番です")))
        .andExpect(content().string(containsString("alice表示")))
        .andExpect(content().string(not(containsString("id=\"turn-form\""))));
    assertEquals(0L, gameRepository.findById(twoHumanGameId).orElseThrow().version());

    // 3. 開始待機中(WAITING)試合への送信 -> 409 でエラーメッセージと待機案内を表示し、操作フォームは非表示
    UUID waitingGameId = UUID.randomUUID();
    gameRepository.insert(new GameState(
        waitingGameId, GameStatus.WAITING, 1, 0, List.of(p1Id, p2Id, p3Id, p4Id), singleHumanPlayers, 0));

    mockMvc.perform(post("/games/" + waitingGameId + "/turns")
            .principal(principal("alice"))
            .param("action", "STUDY")
            .param("requestId", "req-waiting-post")
            .param("version", "0"))
        .andExpect(status().isConflict())
        .andExpect(view().name("game"))
        .andExpect(model().attributeDoesNotExist("turnMessage"))
        .andExpect(content().string(containsString("id=\"turn-error-message\"")))
        .andExpect(content().string(containsString("role=\"alert\"")))
        .andExpect(content().string(not(containsString("id=\"turn-message\""))))
        .andExpect(content().string(containsString("進行中の試合のみ手番を進められます")))
        .andExpect(content().string(containsString("開始待機中")))
        .andExpect(content().string(containsString("この試合はまだ開始されていません")))
        .andExpect(content().string(not(containsString("id=\"turn-form\""))));
    assertEquals(0L, gameRepository.findById(waitingGameId).orElseThrow().version());

    // 4. 終了済み(FINISHED)試合への送信 -> 409 でエラーメッセージと終了バナー・結果リンクを表示し、操作フォームは非表示
    UUID finishedGameId = UUID.randomUUID();
    List<PlayerState> finishedPlayers = List.of(
        new PlayerState(p1Id, 1, "alice", "alice表示", 100, 130, 50, 5, 10000,
            false, false, EnrollmentStatus.GRADUATED, 0, true, 5, 1, false, 6),
        new PlayerState(p2Id, 2, null, "CPU1", 100, 128, 50, 5, 10000,
            true, false, EnrollmentStatus.GRADUATED, 0, true, 5, 2, false, 6),
        new PlayerState(p3Id, 3, null, "CPU2", 100, 126, 50, 5, 10000,
            true, false, EnrollmentStatus.GRADUATED, 0, true, 5, 3, false, 6),
        new PlayerState(p4Id, 4, null, "CPU3", 95, 110, 50, 5, 10000,
            true, false, EnrollmentStatus.REMEDIAL, 1, true, 5, 0, true, 6));
    gameRepository.insert(new GameState(
        finishedGameId, GameStatus.FINISHED, 6, 0, List.of(p1Id, p2Id, p3Id, p4Id), finishedPlayers, 0));

    mockMvc.perform(post("/games/" + finishedGameId + "/turns")
            .principal(principal("alice"))
            .param("action", "STUDY")
            .param("requestId", "req-finished-post")
            .param("version", "0"))
        .andExpect(status().isConflict())
        .andExpect(view().name("game"))
        .andExpect(model().attributeDoesNotExist("turnMessage"))
        .andExpect(content().string(containsString("id=\"turn-error-message\"")))
        .andExpect(content().string(containsString("role=\"alert\"")))
        .andExpect(content().string(not(containsString("id=\"turn-message\""))))
        .andExpect(content().string(containsString("進行中の試合のみ手番を進められます")))
        .andExpect(content().string(containsString("試合が終了しました！")))
        .andExpect(content().string(containsString("/games/" + finishedGameId + "/result")))
        .andExpect(content().string(not(containsString("id=\"turn-form\""))));
    assertEquals(0L, gameRepository.findById(finishedGameId).orElseThrow().version());

    // 5. 卒業済み(GRADUATED)参加者が手番保持の不整合状態でも 409 でエラー表示され、操作フォームは非表示
    UUID graduatedTurnGameId = UUID.randomUUID();
    List<PlayerState> graduatedTurnPlayers = List.of(
        new PlayerState(p1Id, 1, "alice", "alice表示", 100, 130, 50, 5, 10000,
            false, false, EnrollmentStatus.GRADUATED, 0, true, 5, 1, false, 6),
        cpu(p2Id, 2, "CPU1", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p3Id, 3, "CPU2", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p4Id, 4, "CPU3", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0));
    gameRepository.insert(new GameState(
        graduatedTurnGameId, GameStatus.PLAYING, 7, 1, List.of(p1Id, p2Id, p3Id, p4Id), graduatedTurnPlayers, 0));

    mockMvc.perform(post("/games/" + graduatedTurnGameId + "/turns")
            .principal(principal("alice"))
            .param("action", "STUDY")
            .param("requestId", "req-graduated-post")
            .param("version", "0"))
        .andExpect(status().isConflict())
        .andExpect(view().name("game"))
        .andExpect(model().attributeDoesNotExist("turnMessage"))
        .andExpect(content().string(containsString("id=\"turn-error-message\"")))
        .andExpect(content().string(containsString("卒業済みの参加者は行動できません")))
        .andExpect(content().string(not(containsString("id=\"turn-form\""))));
    assertEquals(0L, gameRepository.findById(graduatedTurnGameId).orElseThrow().version());
  }

  @Test
  @DisplayName("Issue #42 AC1: 409エラー理由のnull/空白フォールバックとth:textによるHTMLエスケープを確認する")
  void mockMvcConflictFallbackMessageAndHtmlEscaping() throws Exception {
    List<PlayerState> players = List.of(
        human(p1Id, 1, "alice", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p2Id, 2, "CPU1", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p3Id, 3, "CPU2", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p4Id, 4, "CPU3", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0));
    gameRepository.insert(new GameState(
        gameId, GameStatus.PLAYING, 1, 1, List.of(p1Id, p2Id, p3Id, p4Id), players, 0));

    String fallbackMessage = "他の操作と競合したため処理を完了できませんでした。最新状態を確認してください";

    // reason が null の 409 -> フォールバック文言を表示
    MockMvc nullReasonMvc = buildStandaloneBoardMvc(
        new ThrowingTurnService(new ResponseStatusException(HttpStatus.CONFLICT)));
    nullReasonMvc.perform(post("/games/" + gameId + "/turns")
            .principal(principal("alice"))
            .param("action", "STUDY")
            .param("requestId", "req-null-reason")
            .param("version", "0"))
        .andExpect(status().isConflict())
        .andExpect(view().name("game"))
        .andExpect(content().string(containsString("id=\"turn-error-message\"")))
        .andExpect(content().string(containsString(fallbackMessage)));

    // reason が空白のみの 409 -> フォールバック文言を表示
    MockMvc blankReasonMvc = buildStandaloneBoardMvc(
        new ThrowingTurnService(new ResponseStatusException(HttpStatus.CONFLICT, "   ")));
    blankReasonMvc.perform(post("/games/" + gameId + "/turns")
            .principal(principal("alice"))
            .param("action", "STUDY")
            .param("requestId", "req-blank-reason")
            .param("version", "0"))
        .andExpect(status().isConflict())
        .andExpect(view().name("game"))
        .andExpect(content().string(containsString("id=\"turn-error-message\"")))
        .andExpect(content().string(containsString(fallbackMessage)));

    // reason に HTML タグが含まれる 409 -> th:text により安全にエスケープされる
    MockMvc xssReasonMvc = buildStandaloneBoardMvc(
        new ThrowingTurnService(new ResponseStatusException(HttpStatus.CONFLICT, "<script>alert(1)</script>")));
    xssReasonMvc.perform(post("/games/" + gameId + "/turns")
            .principal(principal("alice"))
            .param("action", "STUDY")
            .param("requestId", "req-xss-reason")
            .param("version", "0"))
        .andExpect(status().isConflict())
        .andExpect(view().name("game"))
        .andExpect(content().string(containsString("&lt;script&gt;alert(1)&lt;/script&gt;")))
        .andExpect(content().string(not(containsString("<script>alert(1)</script>"))));
  }

  @Test
  @DisplayName("Issue #42 AC1: Spring Security有効時の409再描画フォームにCSRFトークンが埋め込まれ再送信できる")
  void mockMvcWithSpringSecurityPreservesCsrfTokenOnConflictAndAllowsResubmit() throws Exception {
    List<PlayerState> players = List.of(
        human(p1Id, 1, "alice", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p2Id, 2, "CPU1", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p3Id, 3, "CPU2", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p4Id, 4, "CPU3", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0));
    gameRepository.insert(new GameState(
        gameId, GameStatus.PLAYING, 1, 1, List.of(p1Id, p2Id, p3Id, p4Id), players, 0));

    MockMvc securedMockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
        .apply(springSecurity())
        .build();
    MockHttpSession session = new MockHttpSession();

    // 実ブラウザと同様に GET /games/{gameId} で本番の CSRF トークンをセッションに発行する
    MvcResult initialGet = securedMockMvc.perform(get("/games/" + gameId)
            .session(session)
            .with(user("alice")))
        .andExpect(status().isOk())
        .andReturn();
    String initialHtml = initialGet.getResponse().getContentAsString();
    String initialCsrf = extractGroup(CSRF_PATTERN, initialHtml);
    String initialRequestId = extractGroup(REQUEST_ID_PATTERN, initialHtml);

    // 1回進めて version=1 にする
    securedMockMvc.perform(post("/games/" + gameId + "/turns")
            .session(session)
            .with(user("alice"))
            .param("_csrf", initialCsrf)
            .param("action", "STUDY")
            .param("requestId", initialRequestId)
            .param("version", "0"))
        .andExpect(status().is3xxRedirection());
    assertEquals(1L, gameRepository.findById(gameId).orElseThrow().version());

    // 古い version=0 で送信 -> 409 で最新盤面が描画され、hidden _csrf がフォームに自動埋め込みされる
    MvcResult conflictResult = securedMockMvc.perform(post("/games/" + gameId + "/turns")
            .session(session)
            .with(user("alice"))
            .param("_csrf", initialCsrf)
            .param("action", "STUDY")
            .param("requestId", "req-sec-stale")
            .param("version", "0"))
        .andExpect(status().isConflict())
        .andExpect(view().name("game"))
        .andExpect(content().string(containsString("id=\"turn-error-message\"")))
        .andExpect(content().string(containsString("name=\"_csrf\"")))
        .andReturn();

    String html = conflictResult.getResponse().getContentAsString();
    String csrfToken = extractGroup(CSRF_PATTERN, html);
    String refreshedRequestId = extractGroup(REQUEST_ID_PATTERN, html);
    String refreshedVersion = extractGroup(VERSION_PATTERN, html);
    assertEquals("1", refreshedVersion);

    // 409 画面のフォームに埋め込まれた _csrf・requestId・version でそのまま再送信すると成功する
    securedMockMvc.perform(post("/games/" + gameId + "/turns")
            .session(session)
            .with(user("alice"))
            .param("_csrf", csrfToken)
            .param("action", "PART_TIME")
            .param("requestId", refreshedRequestId)
            .param("version", refreshedVersion))
        .andExpect(status().is3xxRedirection())
        .andExpect(redirectedUrl("/games/" + gameId));
    assertEquals(2L, gameRepository.findById(gameId).orElseThrow().version());
  }

  @Test
  @DisplayName("Issue #42 AC2: POST /games/{gameId}/turns の 401/403/404/400 エラーが維持され状態が変更されない")
  void mockMvcPostTurnPreservesAuthAuthorizationNotFoundAndBadRequestErrors() throws Exception {
    List<PlayerState> players = List.of(
        human(p1Id, 1, "alice", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p2Id, 2, "CPU1", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p3Id, 3, "CPU2", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p4Id, 4, "CPU3", 1, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0));
    gameRepository.insert(new GameState(
        gameId, GameStatus.PLAYING, 1, 1, List.of(p1Id, p2Id, p3Id, p4Id), players, 0));

    // 401 Unauthorized（未ログイン・盤面情報を漏らさない）
    mockMvc.perform(post("/games/" + gameId + "/turns")
            .param("action", "STUDY")
            .param("requestId", "req-unauth")
            .param("version", "0"))
        .andExpect(status().isUnauthorized())
        .andExpect(content().string(not(containsString("alice表示"))))
        .andExpect(content().string(not(containsString("id=\"turn-error-message\""))));

    // 403 Forbidden（部外者・盤面情報を漏らさない）
    mockMvc.perform(post("/games/" + gameId + "/turns")
            .principal(principal("outsider"))
            .param("action", "STUDY")
            .param("requestId", "req-outsider")
            .param("version", "0"))
        .andExpect(status().isForbidden())
        .andExpect(content().string(not(containsString("alice表示"))))
        .andExpect(content().string(not(containsString("id=\"turn-error-message\""))));

    // 404 Not Found（存在しない試合ID）
    mockMvc.perform(post("/games/" + UUID.randomUUID() + "/turns")
            .principal(principal("alice"))
            .param("action", "STUDY")
            .param("requestId", "req-notfound")
            .param("version", "0"))
        .andExpect(status().isNotFound())
        .andExpect(content().string(not(containsString("id=\"turn-error-message\""))));

    // 400 Bad Request（不正アクション・必須パラメータ欠落・空白 requestId・負/非数値 version・不正UUID）
    mockMvc.perform(post("/games/" + gameId + "/turns")
            .principal(principal("alice"))
            .param("action", "UNKNOWN")
            .param("requestId", "req-bad-action")
            .param("version", "0"))
        .andExpect(status().isBadRequest());
    mockMvc.perform(post("/games/" + gameId + "/turns")
            .principal(principal("alice"))
            .param("requestId", "req-missing-action")
            .param("version", "0"))
        .andExpect(status().isBadRequest());
    mockMvc.perform(post("/games/" + gameId + "/turns")
            .principal(principal("alice"))
            .param("action", "STUDY")
            .param("version", "0"))
        .andExpect(status().isBadRequest());
    mockMvc.perform(post("/games/" + gameId + "/turns")
            .principal(principal("alice"))
            .param("action", "STUDY")
            .param("requestId", "req-missing-ver"))
        .andExpect(status().isBadRequest());
    mockMvc.perform(post("/games/" + gameId + "/turns")
            .principal(principal("alice"))
            .param("action", "STUDY")
            .param("requestId", "   ")
            .param("version", "0"))
        .andExpect(status().isBadRequest());
    mockMvc.perform(post("/games/" + gameId + "/turns")
            .principal(principal("alice"))
            .param("action", "STUDY")
            .param("requestId", "req-neg-ver")
            .param("version", "-1"))
        .andExpect(status().isBadRequest());
    mockMvc.perform(post("/games/" + gameId + "/turns")
            .principal(principal("alice"))
            .param("action", "STUDY")
            .param("requestId", "req-nan-ver")
            .param("version", "abc"))
        .andExpect(status().isBadRequest());
    mockMvc.perform(post("/games/not-a-uuid/turns")
            .principal(principal("alice"))
            .param("action", "STUDY")
            .param("requestId", "req-bad-uuid")
            .param("version", "0"))
        .andExpect(status().isBadRequest());

    // 状態は一切変更されていない
    assertEquals(0L, gameRepository.findById(gameId).orElseThrow().version());

    // 正常実行後に部外者が同一 requestId を再利用しても盤面 HTML は返らず 403 になる
    mockMvc.perform(post("/games/" + gameId + "/turns")
            .principal(principal("alice"))
            .param("action", "STUDY")
            .param("requestId", "req-alice-valid")
            .param("version", "0"))
        .andExpect(status().is3xxRedirection());
    mockMvc.perform(post("/games/" + gameId + "/turns")
            .principal(principal("outsider"))
            .param("action", "STUDY")
            .param("requestId", "req-alice-valid")
            .param("version", "1"))
        .andExpect(status().isForbidden())
        .andExpect(content().string(not(containsString("alice表示"))))
        .andExpect(content().string(not(containsString("id=\"turn-error-message\""))));

    // CPU手番への直接操作は 403 のまま維持される
    UUID cpuTurnGameId = UUID.randomUUID();
    gameRepository.insert(new GameState(
        cpuTurnGameId, GameStatus.PLAYING, 1, 2, List.of(p1Id, p2Id, p3Id, p4Id), players, 0));
    mockMvc.perform(post("/games/" + cpuTurnGameId + "/turns")
            .principal(principal("alice"))
            .param("action", "STUDY")
            .param("requestId", "req-cpu-direct")
            .param("version", "0"))
        .andExpect(status().isForbidden())
        .andExpect(content().string(not(containsString("id=\"turn-error-message\""))));
    assertEquals(0L, gameRepository.findById(cpuTurnGameId).orElseThrow().version());
  }

  private MockMvc buildStandaloneBoardMvc(TurnService turnServiceStub) {
    BoardController controller = new BoardController(
        boardSquareRepository,
        singleObjectProvider(turnServiceStub),
        singleObjectProvider(gameRepository));
    return MockMvcBuilders.standaloneSetup(controller)
        .setViewResolvers((viewName, locale) -> thymeleafViewResolver.resolveViewName(viewName, locale))
        .build();
  }

  private static <T> ObjectProvider<T> singleObjectProvider(T instance) {
    return new ObjectProvider<>() {
      @Override
      public T getObject() throws BeansException {
        return instance;
      }

      @Override
      public T getObject(Object... args) throws BeansException {
        return instance;
      }

      @Override
      public T getIfAvailable() throws BeansException {
        return instance;
      }

      @Override
      public T getIfUnique() throws BeansException {
        return instance;
      }
    };
  }

  private final class ThrowingTurnService extends TurnService {
    private final RuntimeException exceptionToThrow;

    ThrowingTurnService(RuntimeException exceptionToThrow) {
      super(
          gameRepository,
          new MovementService(new SequenceRandom(new int[] { 1 }, new double[] { 0.0 }), boardSquareRepository),
          monthlyActionService,
          new SemesterExamService(new SequenceRandom(new int[] { 0 }, new double[] { 0.0 })),
          graduationService,
          new SequenceRandom(new int[] { 0 }, new double[] { 0.0 }));
      this.exceptionToThrow = exceptionToThrow;
    }

    @Override
    public TurnExecutionResult executeTurn(
        UUID targetGameId, String loginName, MonthlyAction action, String requestId, long expectedVersion,
        int intensiveCourses) {
      throw exceptionToThrow;
    }
  }

  private static String extractGroup(Pattern pattern, String text) {
    Matcher matcher = pattern.matcher(text);
    assertTrue(matcher.find(), "Pattern not found: " + pattern);
    return matcher.group(1);
  }

  /** テスト用に一定の整数列・浮動小数列を巡回返却する乱数生成器。 */
  // ---- Issue #63 集中講義 ----

  /** 6か月目・aliceの手番で、aliceの後はCPU3人が続き、同じリクエスト内で半期判定まで進む盤面を作る。 */
  private void insertMonth6Game(int aliceMoney, int cpu1Money, int cpu2Money, int cpu3Money) {
    List<PlayerState> players = List.of(
        human(p1Id, 1, "alice", 2, 0, 50, 0, aliceMoney, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p2Id, 2, "CPU1", 2, 0, 50, 0, cpu1Money, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p3Id, 3, "CPU2", 2, 0, 50, 0, cpu2Money, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p4Id, 4, "CPU3", 2, 0, 50, 0, cpu3Money, false, EnrollmentStatus.ENROLLED, 0, false, 0));
    gameRepository.insert(new GameState(
        gameId, GameStatus.PLAYING, 6, 1, List.of(p1Id, p2Id, p3Id, p4Id), players, 0));
  }

  private long countAssessments(UUID participantId) {
    return gameRepository.findAssessmentResults(gameId, 6).stream()
        .filter(r -> r.participantId().equals(participantId))
        .count();
  }

  @Test
  @DisplayName("#63 AC1/AC4: 2科目を選んだ人間とCPUは集中講義の料金を払い、10科目で判定される")
  void intensiveCoursesAreChargedAndAddedToSemesterExam() {
    // CPU1は2科目分払える、CPU2は1科目分だけ、CPU3は払えない
    insertMonth6Game(120000, 130000, 70000, 10000);
    // 出目1（2→3 講義マス）、CPUは勉強（所持金が変わらない）、全科目合格
    TurnService service = newFixedTurnService(1, 0, 0.90, 0.0);

    TurnExecutionResult result = service.executeTurn(
        gameId, "alice", MonthlyAction.STUDY, "req-intensive-1", 0, 2);

    assertTrue(result.semesterAssessed());
    GameState saved = result.gameState();
    assertEquals(20000, saved.players().get(0).money(), "alice: 120,000 - 50,000 × 2");
    assertEquals(30000, saved.players().get(1).money(), "CPU1: 130,000 - 50,000 × 2");
    assertEquals(20000, saved.players().get(2).money(), "CPU2: 70,000 - 50,000 × 1");
    assertEquals(10000, saved.players().get(3).money(), "CPU3: 払えないので変わらない");

    assertEquals(10, countAssessments(p1Id));
    assertEquals(10, countAssessments(p2Id));
    assertEquals(9, countAssessments(p3Id));
    assertEquals(8, countAssessments(p4Id));
    assertEquals(20, saved.players().get(0).credits(), "10科目すべて合格で20単位");

    // 判定後は選択が0に戻る
    assertTrue(saved.players().stream().allMatch(p -> p.intensiveCourses() == 0));
  }

  @Test
  @DisplayName("#63 AC2: 所持金が1科目分しかないときは、2科目を選んでも1科目だけ受ける")
  void intensiveCoursesAreLimitedByMoney() {
    insertMonth6Game(70000, 0, 0, 0);
    TurnService service = newFixedTurnService(1, 0, 0.90, 0.0);

    TurnExecutionResult result = service.executeTurn(
        gameId, "alice", MonthlyAction.STUDY, "req-intensive-2", 0, 2);

    assertEquals(20000, result.gameState().players().get(0).money());
    assertEquals(9, countAssessments(p1Id));
  }

  @Test
  @DisplayName("#63: 集中講義の科目数が範囲外なら400")
  void intensiveCoursesOutOfRangeIsBadRequest() {
    insertMonth6Game(120000, 0, 0, 0);
    TurnService service = newFixedTurnService(1, 0, 0.90, 0.0);
    ResponseStatusException ex = assertThrows(ResponseStatusException.class,
        () -> service.executeTurn(gameId, "alice", MonthlyAction.STUDY, "req-intensive-3", 0, 3));
    assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
  }

  @Test
  @DisplayName("#63 AC3: 集中講義の選択欄は半期判定がある月の自分の手番だけ表示される")
  void intensiveChoiceIsShownOnlyInSemesterMonth() throws Exception {
    insertMonth6Game(120000, 0, 0, 0);
    mockMvc.perform(get("/games/" + gameId).principal(principal("alice")))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("name=\"intensiveCourses\"")));

    jdbcTemplate.update("UPDATE game SET game_month = 5 WHERE game_id = ?", gameId.toString());
    mockMvc.perform(get("/games/" + gameId).principal(principal("alice")))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("あなたの手番です")))
        .andExpect(content().string(not(containsString("name=\"intensiveCourses\""))));
  }

  // ---- Issue #64 ハプニングマス ----

  /** 1か月目・全員マス2。出目3で全員がマス5（ハプニング）に止まる盤面を作る。 */
  private void insertGameBeforeHappening(int aliceMoney) {
    List<PlayerState> players = List.of(
        human(p1Id, 1, "alice", 2, 0, 50, 0, aliceMoney, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p2Id, 2, "CPU1", 2, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p3Id, 3, "CPU2", 2, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p4Id, 4, "CPU3", 2, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0));
    gameRepository.insert(new GameState(
        gameId, GameStatus.PLAYING, 1, 1, List.of(p1Id, p2Id, p3Id, p4Id), players, 0));
  }

  @Test
  @DisplayName("#64 AC2/AC5: ハプニングマスで「親の機嫌がいい」を引くと所持金+30,000円、手番メッセージに表示、再送しても二重適用しない")
  void happeningIsAppliedAndShownOnce() {
    insertGameBeforeHappening(10000);
    // 出目3（2→5）。出来事の抽選に使う乱数0.35は「親の機嫌がいい」
    TurnService service = newFixedTurnService(3, 0, 0.35, 0.0);

    TurnExecutionResult result = service.executeTurn(gameId, "alice", MonthlyAction.STUDY, "req-hap-1", 0);

    assertEquals(LandingEventType.HAPPENING, result.executedSteps().get(0).landingEventType());
    assertEquals(40000, result.gameState().players().get(0).money());
    assertTrue(result.summaryMessage().contains("[ハプニング: 親の機嫌がいい（所持金+30,000円）]"),
        result.summaryMessage());

    TurnExecutionResult replay = service.executeTurn(gameId, "alice", MonthlyAction.STUDY, "req-hap-1", 0);
    assertTrue(replay.idempotentReplay());
    assertEquals(40000, gameRepository.findById(gameId).orElseThrow().players().get(0).money());
  }

  @Test
  @DisplayName("#64 AC4: 所持金10,000円で「スマホの画面を割った」を引くと0円になる（負にならない）")
  void happeningDoesNotMakeMoneyNegative() {
    insertGameBeforeHappening(10000);
    // 0.92 × 17.5 = 16.1 は「スマホの画面を割った」（15.0〜17.0）
    TurnService service = newFixedTurnService(3, 0, 0.92, 0.0);

    TurnExecutionResult result = service.executeTurn(gameId, "alice", MonthlyAction.STUDY, "req-hap-2", 0);

    assertEquals(0, result.gameState().players().get(0).money());
  }

  @Test
  @DisplayName("#64 AC3: 次の半期の合格率-10は半期判定で使われ、判定後に0へ戻る")
  void nextSemesterPassRateBonusIsUsedAndReset() {
    insertMonth6Game(10000, 10000, 10000, 10000);
    jdbcTemplate.update("UPDATE game_player SET next_pass_rate_bonus = -10 WHERE participant_id = ?",
        p1Id.toString());
    // 出目1（2→3 神講義）、全員勉強で学力 50 + 10 + 10 = 70 → 合格率75%。乱数0.7は
    // 補正なし（75%）なら合格、aliceだけ補正-10（65%）なので不合格
    TurnService service = newFixedTurnService(1, 0, 0.90, 0.7);

    TurnExecutionResult result = service.executeTurn(gameId, "alice", MonthlyAction.STUDY, "req-hap-3", 0);

    GameState saved = result.gameState();
    assertEquals(0, saved.players().get(0).credits(), "alice は補正-10で全科目不合格");
    assertEquals(16, saved.players().get(1).credits(), "CPU1 は補正なしで全科目合格");
    assertEquals(0, saved.players().get(0).nextPassRateBonus(), "判定後は0に戻る");
  }

  // ---- Issue #65 良い・悪いマス ----

  /** 1か月目・全員同じマスから始める盤面を作る。 */
  private void insertGameAllAt(int squareId) {
    List<PlayerState> players = List.of(
        human(p1Id, 1, "alice", squareId, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p2Id, 2, "CPU1", squareId, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p3Id, 3, "CPU2", squareId, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0),
        cpu(p4Id, 4, "CPU3", squareId, 0, 50, 0, 10000, false, EnrollmentStatus.ENROLLED, 0, false, 0));
    gameRepository.insert(new GameState(
        gameId, GameStatus.PLAYING, 1, 1, List.of(p1Id, p2Id, p3Id, p4Id), players, 0));
  }

  @Test
  @DisplayName("#65 AC2/AC5: 勉強して鬼教授の講義に止まると影響なし、アルバイトしたCPUは次の半期の合格率-10")
  void oniProfessorSquareDependsOnAction() {
    insertGameAllAt(3);
    // 出目3（3→6 鬼教授の講義）。CPUの行動はアルバイト（インデックス2）
    TurnService service = newFixedTurnService(3, 2, 0.90, 0.0);

    TurnExecutionResult result = service.executeTurn(gameId, "alice", MonthlyAction.STUDY, "req-oni-1", 0);

    GameState saved = result.gameState();
    assertEquals(0, saved.players().get(0).nextPassRateBonus(), "alice は勉強したので影響なし");
    assertEquals(-10, saved.players().get(1).nextPassRateBonus(), "CPU1 はアルバイトしたので-10");
    assertTrue(result.summaryMessage().contains("[鬼教授の講義: 予習していたので影響なし]"),
        result.summaryMessage());
  }

  @Test
  @DisplayName("#65 AC3: アルバイトして鬼教授の講義に止まると、次の半期判定で合格率が10ポイント下がる")
  void oniProfessorPenaltyIsUsedInSemester() {
    insertMonth6Game(10000, 10000, 10000, 10000);
    jdbcTemplate.update("UPDATE game_player SET square_id = 3 WHERE game_id = ?", gameId.toString());
    // 出目3（3→6 鬼教授の講義）。alice はアルバイト（学力 50 - 2 = 48 → 合格率64%、補正-10で54%）。
    // CPUは勉強（学力60 → 70%）。乱数0.6は alice だけ不合格
    TurnService service = newFixedTurnService(3, 0, 0.90, 0.6);

    TurnExecutionResult result = service.executeTurn(gameId, "alice", MonthlyAction.PART_TIME, "req-oni-2", 0);

    GameState saved = result.gameState();
    assertEquals(0, saved.players().get(0).credits());
    assertEquals(16, saved.players().get(1).credits());
    assertEquals(0, saved.players().get(0).nextPassRateBonus(), "判定後は0に戻る");
  }

  @Test
  @DisplayName("#65 AC4: アルバイトしてホワイトバイトに止まると、月の収入に加えて+10,000円")
  void whiteJobSquareAddsMoney() {
    insertGameAllAt(4);
    // 出目3（4→7 ホワイトバイト）
    TurnService service = newFixedTurnService(3, 0, 0.90, 0.0);

    TurnExecutionResult result = service.executeTurn(gameId, "alice", MonthlyAction.PART_TIME, "req-white-1", 0);

    assertEquals(40000, result.gameState().players().get(0).money());
    assertTrue(result.summaryMessage().contains("[ホワイトバイト: 所持金+10,000円]"), result.summaryMessage());
  }

  private static final class SequenceRandom implements RandomGenerator {
    private final int[] ints;
    private final double[] doubles;
    private final AtomicInteger intIdx = new AtomicInteger();
    private final AtomicInteger doubleIdx = new AtomicInteger();

    SequenceRandom(int[] ints, double[] doubles) {
      this.ints = ints;
      this.doubles = doubles;
    }

    @Override
    public int nextInt(int origin, int bound) {
      int value = ints[intIdx.getAndIncrement() % ints.length];
      if (value < origin || value >= bound) {
        return origin;
      }
      return value;
    }

    @Override
    public int nextInt(int bound) {
      return nextInt(0, bound);
    }

    @Override
    public double nextDouble() {
      return doubles[doubleIdx.getAndIncrement() % doubles.length];
    }

    @Override
    public long nextLong() {
      return nextInt(0, Integer.MAX_VALUE);
    }
  }
}
