package oit.is.team7.isdev26team4.game;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import java.util.random.RandomGenerator;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import oit.is.team7.isdev26team4.event.MonthlyActionService;
import oit.is.team7.isdev26team4.event.MonthlyActionService.MonthlyAction;
import oit.is.team7.isdev26team4.event.MonthlyActionService.MonthlyResult;
import oit.is.team7.isdev26team4.game.GameRepository.AssessmentRecord;
import oit.is.team7.isdev26team4.game.GameRepository.AssessmentResult;
import oit.is.team7.isdev26team4.game.GameRepository.GameState;
import oit.is.team7.isdev26team4.game.GameRepository.PlayerState;
import oit.is.team7.isdev26team4.game.GameRepository.RequestRecord;
import oit.is.team7.isdev26team4.game.MovementService.GameStatus;
import oit.is.team7.isdev26team4.game.MovementService.GameTurnState;
import oit.is.team7.isdev26team4.game.MovementService.LandingEventType;
import oit.is.team7.isdev26team4.game.MovementService.MoveOutcome;
import oit.is.team7.isdev26team4.game.MovementService.PlayerMoveState;
import oit.is.team7.isdev26team4.event.HappeningService;
import oit.is.team7.isdev26team4.event.HappeningService.Happening;
import oit.is.team7.isdev26team4.event.SquareEffectService;
import oit.is.team7.isdev26team4.event.SquareEffectService.SquareEffect;
import oit.is.team7.isdev26team4.exam.SemesterExamService;
import oit.is.team7.isdev26team4.exam.SemesterExamService.CourseResult;
import oit.is.team7.isdev26team4.exam.SemesterExamService.SemesterResult;
import oit.is.team7.isdev26team4.result.GraduationService;
import oit.is.team7.isdev26team4.result.GraduationService.AssessmentContext;
import oit.is.team7.isdev26team4.result.GraduationService.EnrollmentStatus;
import oit.is.team7.isdev26team4.result.GraduationService.StudentStatus;

/**
 * 1手番の月次行動・サイコロ移動・到着イベント・CPU連続手番・月末の半期決算/卒業判定・年部費を統合する進行サービス（Issue #12）。
 * requestId の冪等性検証と version による楽観ロックを通じて、二重進行や競合更新を防ぐ。
 */
@Service
public class TurnService {

  public static final int BASE_EXCHANGE_PERCENT = 50;
  public static final int EXCHANGE_PERCENT_PER_CONNECTION = 5;
  public static final int MAX_EXCHANGE_PERCENT = 95;
  public static final int FINISH_GRADUATED_THRESHOLD = 3;
  public static final int MAX_REQUEST_ID_LENGTH = 128;
  private static final int MONTHS_PER_ACADEMIC_YEAR = 12;
  // 人間参加者が全員卒業した後に残ったCPU同士の留年が極端に長引き、この上限を超過した場合は
  // 無限ループ防止のため IllegalStateException（HTTP 500・状態未保存）となる。
  // 通常の合格率・パラメータ設計では発生確率が極めて低い前提の安全弁。
  private static final int MAX_CONSECUTIVE_CPU_STEPS = 2000;
  private static final int MAX_SUMMARY_EVENTS = 12;
  private static final int SUMMARY_HEAD_EVENTS = 3;
  private static final int SUMMARY_TAIL_EVENTS = 5;

  /** 1人分の手番処理結果（画面表示・テスト検証用）。 */
  public record TurnStepSummary(
      int playerNumber,
      String displayName,
      boolean cpu,
      MonthlyAction action,
      boolean circleRejected,
      int rolledNumber,
      int movedFrom,
      int movedTo,
      LandingEventType landingEventType,
      boolean exchangeSucceeded,
      int creditsAfter,
      int academicAfter,
      int connectionsAfter,
      int moneyAfter,
      String happeningMessage,
      String squareEffectMessage) {
  }

  /** 人間手番＋後続CPU手番の一連の処理結果。 */
  public record TurnExecutionResult(
      GameState gameState,
      boolean idempotentReplay,
      List<TurnStepSummary> executedSteps,
      boolean semesterAssessed,
      int assessedMonth,
      List<Integer> assessedMonths,
      List<AssessmentRecord> assessmentRecords,
      String summaryMessage) {
  }

  private final GameRepository gameRepository;
  private final MovementService movementService;
  private final MonthlyActionService monthlyActionService;
  private final SemesterExamService semesterExamService;
  private final GraduationService graduationService;
  private final RandomGenerator random;

  @Autowired
  public TurnService(
      GameRepository gameRepository,
      MovementService movementService,
      MonthlyActionService monthlyActionService,
      SemesterExamService semesterExamService,
      GraduationService graduationService) {
    this(gameRepository, movementService, monthlyActionService, semesterExamService, graduationService, new Random());
  }

  /** テストで交流抽選・CPU行動選択の乱数列を固定するためのコンストラクタ。 */
  public TurnService(
      GameRepository gameRepository,
      MovementService movementService,
      MonthlyActionService monthlyActionService,
      SemesterExamService semesterExamService,
      GraduationService graduationService,
      RandomGenerator random) {
    if (gameRepository == null || movementService == null || monthlyActionService == null
        || semesterExamService == null || graduationService == null || random == null) {
      throw new IllegalArgumentException("依存サービスと乱数生成器は必須です");
    }
    this.gameRepository = gameRepository;
    this.movementService = movementService;
    this.monthlyActionService = monthlyActionService;
    this.semesterExamService = semesterExamService;
    this.graduationService = graduationService;
    this.random = random;
  }

  /** 交流イベント成功率 = min(95%, 50% + 人脈 × 5%)。 */
  public double exchangeSuccessRate(int connections) {
    if (connections < 0) {
      throw new IllegalArgumentException("人脈は0以上です");
    }
    // 人脈が大きくても掛け算で桁あふれしないよう、上限到達に必要な人数で先に打ち切る
    int maxConnectionsForCap = (MAX_EXCHANGE_PERCENT - BASE_EXCHANGE_PERCENT) / EXCHANGE_PERCENT_PER_CONNECTION + 1;
    int cappedConnections = Math.min(connections, maxConnectionsForCap);
    int percent = Math.min(
        MAX_EXCHANGE_PERCENT,
        BASE_EXCHANGE_PERCENT + cappedConnections * EXCHANGE_PERCENT_PER_CONNECTION);
    return percent / 100.0;
  }

  /**
   * 人間参加者の月次行動を確定し、必要な月末処理および後続CPU手番をまとめて保存する。
   */
  public TurnExecutionResult executeTurn(
      UUID gameId, String loginName, MonthlyAction action, String requestId, long expectedVersion) {
    return executeTurn(gameId, loginName, action, requestId, expectedVersion, 0);
  }

  /**
   * intensiveCourses は、半期判定がある月の手番で選ぶ集中講義の科目数（0〜2）。
   * 半期判定がない月は無視して0として扱う。
   */
  public TurnExecutionResult executeTurn(
      UUID gameId, String loginName, MonthlyAction action, String requestId, long expectedVersion,
      int intensiveCourses) {
    if (gameId == null || loginName == null || loginName.isBlank()
        || action == null || requestId == null || requestId.isBlank() || expectedVersion < 0
        || intensiveCourses < 0 || intensiveCourses > SemesterExamService.MAX_INTENSIVE_COURSES) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "入力パラメータが不正です");
    }
    String normalizedRequestId = requestId.trim();
    if (normalizedRequestId.length() > MAX_REQUEST_ID_LENGTH) {
      throw new ResponseStatusException(
          HttpStatus.BAD_REQUEST, "リクエストIDは" + MAX_REQUEST_ID_LENGTH + "文字以内で指定してください");
    }

    String endpoint = "/games/" + gameId + "/turns";
    String fingerprint = "action=" + action.name()
        + (intensiveCourses > 0 ? ",intensive=" + intensiveCourses : "");

    // 冪等性検証は version 検証より先に実施する（docs/game-api.md 3. 共通規則）
    Optional<RequestRecord> existingRequest = gameRepository.findRequest(normalizedRequestId);
    if (existingRequest.isPresent()) {
      return resolveExistingRequest(gameId, existingRequest.get(), loginName, endpoint, fingerprint);
    }

    GameState current = gameRepository.findById(gameId)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "試合が見つかりません"));

    // 初回確認後に同じリクエストが保存された場合、更新後の手番を検証する前に冪等リプレイとして解決する
    Optional<RequestRecord> requestAfterStateRead = gameRepository.findRequest(normalizedRequestId);
    if (requestAfterStateRead.isPresent()) {
      return resolveExistingRequest(gameId, requestAfterStateRead.get(), loginName, endpoint, fingerprint);
    }

    PlayerState viewer = findHumanParticipant(current, loginName)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "この試合に参加していません"));

    if (current.status() != GameStatus.PLAYING) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "進行中の試合のみ手番を進められます");
    }

    PlayerState currentTurnPlayer = findPlayerByNumber(current, current.currentPlayerNumber());
    if (currentTurnPlayer.cpu()) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "CPUの手番に対して直接操作はできません");
    }
    if (!currentTurnPlayer.participantId().equals(viewer.participantId())) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "現在は他の参加者の手番です");
    }
    if (currentTurnPlayer.enrollmentStatus() == EnrollmentStatus.GRADUATED) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "卒業済みの参加者は行動できません");
    }
    if (current.version() != expectedVersion) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "試合状態が更新されています。再読み込みしてください");
    }

    List<TurnStepSummary> executedSteps = new ArrayList<>();
    List<AssessmentRecord> allAssessments = new ArrayList<>();
    List<Integer> assessedMonths = new ArrayList<>();
    List<String> summaryEvents = new ArrayList<>();

    StepOutcome humanStep = executeSingleTurn(current, action, intensiveCourses);
    GameState workingState = humanStep.nextState();
    executedSteps.add(humanStep.stepSummary());
    summaryEvents.add(formatStepSummary(humanStep.stepSummary()));
    if (!humanStep.assessments().isEmpty()) {
      allAssessments.addAll(humanStep.assessments());
      assessedMonths.add(humanStep.assessedMonth());
      summaryEvents.add(humanStep.assessedMonth() + "か月目の半期決算を実施しました");
    }

    // 次の手番がCPUの間は、次の人間の手番または FINISHED まで連続自動実行する
    int cpuSteps = 0;
    while (workingState.status() == GameStatus.PLAYING && isCurrentPlayerCpu(workingState)) {
      cpuSteps++;
      if (cpuSteps > MAX_CONSECUTIVE_CPU_STEPS) {
        throw new IllegalStateException("CPU連続手番の上限を超えました");
      }
      MonthlyAction cpuAction = chooseCpuAction();
      // CPUの集中講義は半期判定のときに払える範囲で最大を選ぶため、ここでは0を渡す
      StepOutcome cpuStep = executeSingleTurn(workingState, cpuAction, 0);
      workingState = cpuStep.nextState();
      executedSteps.add(cpuStep.stepSummary());
      summaryEvents.add(formatStepSummary(cpuStep.stepSummary()));
      if (!cpuStep.assessments().isEmpty()) {
        allAssessments.addAll(cpuStep.assessments());
        assessedMonths.add(cpuStep.assessedMonth());
        summaryEvents.add(cpuStep.assessedMonth() + "か月目の半期決算を実施しました");
      }
    }

    if (workingState.status() == GameStatus.FINISHED) {
      summaryEvents.add("卒業者3人以上のため試合終了！");
    }

    String summaryMessage = buildSummaryMessage(summaryEvents);
    RequestRecord requestRecord = new RequestRecord(
        normalizedRequestId, loginName, endpoint, fingerprint, HttpStatus.FOUND.value(), summaryMessage, Instant.now());

    boolean updated;
    try {
      updated = gameRepository.update(workingState, expectedVersion, allAssessments, requestRecord);
    } catch (DuplicateKeyException ex) {
      Optional<RequestRecord> concurrent = gameRepository.findRequest(normalizedRequestId);
      if (concurrent.isPresent()) {
        return resolveExistingRequest(gameId, concurrent.get(), loginName, endpoint, fingerprint);
      }
      throw new ResponseStatusException(HttpStatus.CONFLICT, "重複リクエストにより更新できませんでした", ex);
    }

    if (!updated) {
      Optional<RequestRecord> concurrent = gameRepository.findRequest(normalizedRequestId);
      if (concurrent.isPresent()) {
        return resolveExistingRequest(gameId, concurrent.get(), loginName, endpoint, fingerprint);
      }
      throw new ResponseStatusException(HttpStatus.CONFLICT, "他の操作と競合しました。最新状態でやり直してください");
    }

    // update() 成功後の確定 version は expectedVersion + 1 のため、他プレイヤー割り込みによるズレを避けて確定状態をそのまま返す
    GameState saved = new GameState(
        workingState.gameId(),
        workingState.status(),
        workingState.month(),
        workingState.currentPlayerNumber(),
        workingState.turnOrder(),
        workingState.players(),
        expectedVersion + 1);
    int lastAssessedMonth = assessedMonths.isEmpty() ? 0 : assessedMonths.getLast();
    return new TurnExecutionResult(
        saved, false, List.copyOf(executedSteps), !assessedMonths.isEmpty(), lastAssessedMonth,
        List.copyOf(assessedMonths), List.copyOf(allAssessments), summaryMessage);
  }

  private TurnExecutionResult resolveExistingRequest(
      UUID gameId, RequestRecord record, String loginName, String endpoint, String fingerprint) {
    if (!record.username().equals(loginName)
        || !record.endpoint().equals(endpoint)
        || !record.fingerprint().equals(fingerprint)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "このリクエストIDは別の操作で既に使用されています");
    }
    GameState saved = gameRepository.findById(gameId)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "試合が見つかりません"));
    return new TurnExecutionResult(
        saved, true, List.of(), false, 0, List.of(), List.of(), record.responseBody());
  }

  private record StepOutcome(
      GameState nextState,
      TurnStepSummary stepSummary,
      List<AssessmentRecord> assessments,
      int assessedMonth) {
  }

  private StepOutcome executeSingleTurn(GameState state, MonthlyAction action, int intensiveCourses) {
    PlayerState actor = findPlayerByNumber(state, state.currentPlayerNumber());
    // 集中講義の選択は、半期判定がある月だけ保存する
    int savedIntensiveCourses = isSemesterAssessmentMonth(state.month()) ? intensiveCourses : 0;

    // 1. 月次行動（勉強・サークル・アルバイト）の解決
    MonthlyActionService.StudentStatus actionInput = new MonthlyActionService.StudentStatus(
        actor.academic(), actor.connections(), actor.money(), actor.circleMember());
    MonthlyResult actionResult = monthlyActionService.applyMonthlyAction(actionInput, action);

    // 2. サーバー側サイコロと移動計算（手番順は turnOrder に揃えて MovementService へ渡す）
    GameTurnState turnState = toGameTurnState(state);
    MoveOutcome moveOutcome = movementService.moveWithRandomDice(turnState, actor.playerNumber());

    // 3. 到着マスイベント（EVENT かつ留年中でない場合のみ交流判定）
    int connectionsAfterEvent = actionResult.status().connections();
    boolean exchangeSucceeded = false;
    if (moveOutcome.landingEventType() == LandingEventType.EVENT) {
      if (random.nextDouble() < exchangeSuccessRate(connectionsAfterEvent)) {
        connectionsAfterEvent++;
        exchangeSucceeded = true;
      }
    }

    // 4. ハプニングマス: 出来事を1枚引いて反映する（学力は0〜100、所持金は0円未満にしない）
    int academicAfterEvent = actionResult.status().academic();
    int moneyAfterEvent = actionResult.status().money();
    int nextPassRateBonus = actor.nextPassRateBonus();
    int nextPastExams = actor.nextPastExams();
    int nextDropCourses = actor.nextDropCourses();
    String happeningMessage = null;
    if (moveOutcome.landingEventType() == LandingEventType.HAPPENING) {
      Happening happening = HappeningService.draw(random);
      academicAfterEvent = Math.max(0, Math.min(100, academicAfterEvent + happening.academic()));
      moneyAfterEvent = Math.max(0, moneyAfterEvent + happening.money());
      connectionsAfterEvent += happening.connections();
      nextPassRateBonus += happening.passRateBonus();
      nextPastExams += happening.pastExams();
      nextDropCourses += happening.dropCourses();
      happeningMessage = happening.name() + "（" + happening.effect() + "）";
    }

    // 5. 良い・悪いマス: 止まったマスの種類と、この月の行動で効果が決まる
    String squareEffectMessage = null;
    SquareEffect squareEffect = SquareEffectService.effectOf(
        movementService.squareTypeAt(moveOutcome.movedTo()), action);
    if (squareEffect != null) {
      academicAfterEvent = Math.max(0, Math.min(100, academicAfterEvent + squareEffect.academic()));
      moneyAfterEvent = Math.max(0, moneyAfterEvent + squareEffect.money());
      connectionsAfterEvent += squareEffect.connections();
      nextPassRateBonus += squareEffect.passRateBonus();
      squareEffectMessage = squareEffect.message();
    }

    PlayerState updatedActor = new PlayerState(
        actor.participantId(),
        actor.playerNumber(),
        actor.loginName(),
        actor.displayName(),
        moveOutcome.movedTo(),
        actor.credits(),
        academicAfterEvent,
        connectionsAfterEvent,
        moneyAfterEvent,
        actor.cpu(),
        actionResult.status().circleMember(),
        actor.enrollmentStatus(),
        actor.repeatYears(),
        moveOutcome.hasReachedGoal(),
        moveOutcome.firstGoalMonth(),
        actor.graduationRank(),
        actor.worst(),
        actor.lastAssessmentMonth(),
        savedIntensiveCourses,
        nextPassRateBonus,
        nextPastExams,
        nextDropCourses);

    List<PlayerState> updatedPlayers = replacePlayer(state.players(), updatedActor);
    TurnStepSummary stepSummary = new TurnStepSummary(
        updatedActor.playerNumber(),
        updatedActor.displayName(),
        updatedActor.cpu(),
        action,
        actionResult.circleRejected(),
        moveOutcome.rolledNumber(),
        moveOutcome.movedFrom(),
        moveOutcome.movedTo(),
        moveOutcome.landingEventType(),
        exchangeSucceeded,
        updatedActor.credits(),
        updatedActor.academic(),
        updatedActor.connections(),
        updatedActor.money(),
        happeningMessage,
        squareEffectMessage);

    if (!moveOutcome.roundCompleted()) {
      GameState next = new GameState(
          state.gameId(),
          GameStatus.PLAYING,
          state.month(),
          moveOutcome.nextPlayerNumber(),
          state.turnOrder(),
          updatedPlayers,
          state.version());
      return new StepOutcome(next, stepSummary, List.of(), 0);
    }

    // 4. 全未卒業者の手番完了後: 6か月境界なら半期決算と卒業・留年判定を実行
    List<AssessmentRecord> semesterRecords = List.of();
    int assessedMonth = 0;
    if (moveOutcome.semesterAssessmentDue()) {
      SemesterOutcome semesterOutcome = runSemesterAssessment(state.month(), state.turnOrder(), updatedPlayers);
      updatedPlayers = semesterOutcome.players();
      semesterRecords = semesterOutcome.assessments();
      if (!semesterRecords.isEmpty()) {
        assessedMonth = state.month();
      }
    }

    // 5. 累計卒業者が3人以上（または全員卒業）なら FINISHED 確定（ワースト付与、月を進めず手番0にする）
    long graduatedCount = updatedPlayers.stream()
        .filter(p -> p.enrollmentStatus() == EnrollmentStatus.GRADUATED)
        .count();
    if (graduatedCount >= FINISH_GRADUATED_THRESHOLD || graduatedCount == updatedPlayers.size()) {
      List<PlayerState> finishedPlayers = markRemainingAsWorst(updatedPlayers);
      GameState finished = new GameState(
          state.gameId(),
          GameStatus.FINISHED,
          state.month(),
          0,
          state.turnOrder(),
          finishedPlayers,
          state.version());
      return new StepOutcome(finished, stepSummary, semesterRecords, assessedMonth);
    }

    // 6. 継続なら月を1進め、年度開始月（13, 25, 37, ...）に入る場合のみ年部費を徴収する
    int nextMonth = moveOutcome.nextMonth();
    if (isAnnualFeeMonth(nextMonth)) {
      updatedPlayers = collectAnnualFeesForYearStart(updatedPlayers);
    }
    int nextPlayerNumber = findFirstActivePlayerNumber(state.turnOrder(), updatedPlayers);

    GameState nextMonthState = new GameState(
        state.gameId(),
        GameStatus.PLAYING,
        nextMonth,
        nextPlayerNumber,
        state.turnOrder(),
        updatedPlayers,
        state.version());
    return new StepOutcome(nextMonthState, stepSummary, semesterRecords, assessedMonth);
  }

  private record SemesterOutcome(List<PlayerState> players, List<AssessmentRecord> assessments) {
  }

  private SemesterOutcome runSemesterAssessment(
      int month, List<UUID> turnOrder, List<PlayerState> players) {
    Map<UUID, PlayerState> playerById = new HashMap<>();
    for (PlayerState player : players) {
      playerById.put(player.participantId(), player);
    }

    List<AssessmentRecord> records = new ArrayList<>();
    Map<UUID, Integer> settledCredits = new HashMap<>();
    Map<UUID, Integer> moneyAfterFee = new HashMap<>();
    List<PlayerState> examTargets = new ArrayList<>();

    // 手番順で未卒業かつ当月未判定の参加者の過去問入手・科目合否・単位加算を行う
    for (UUID participantId : turnOrder) {
      PlayerState player = playerById.get(participantId);
      if (player.enrollmentStatus() == EnrollmentStatus.GRADUATED
          || player.lastAssessmentMonth() >= month) {
        continue;
      }
      // 集中講義: 人間は選んだ科目数、CPUは最大。所持金が足りなければ払える科目数だけ受ける
      int requested = player.cpu() ? SemesterExamService.MAX_INTENSIVE_COURSES : player.intensiveCourses();
      int extraCourses = Math.min(requested, player.money() / SemesterExamService.INTENSIVE_COURSE_FEE);
      moneyAfterFee.put(participantId, player.money() - extraCourses * SemesterExamService.INTENSIVE_COURSE_FEE);
      SemesterResult result = semesterExamService.settle(player.connections(), player.academic(),
          player.credits(), SemesterExamService.COURSES_PER_SEMESTER + extraCourses,
          player.nextPassRateBonus(), player.nextPastExams(), player.nextDropCourses());
      for (CourseResult course : result.courses()) {
        AssessmentResult assessmentResult = course.passed() ? AssessmentResult.PASSED : AssessmentResult.REMEDIAL;
        int earnedCredits = course.passed() ? SemesterExamService.CREDITS_PER_COURSE : 0;
        records.add(new AssessmentRecord(
            player.participantId(), month, course.courseNumber(), assessmentResult, earnedCredits));
      }
      settledCredits.put(player.participantId(), result.totalCredits());
      examTargets.add(player);
    }

    // 同半期に複数人が卒業する場合の順位を決定（単位降順 → 留年昇順 → 半期手番順 → playerNumber昇順）
    Map<UUID, Integer> turnOrderRanks = new HashMap<>();
    for (int i = 0; i < turnOrder.size(); i++) {
      turnOrderRanks.put(turnOrder.get(i), i);
    }

    List<PlayerState> newGraduates = examTargets.stream()
        .filter(p -> p.hasReachedGoal() && settledCredits.get(p.participantId()) >= GraduationService.REQUIRED_CREDITS)
        .sorted(Comparator
            .comparingInt((PlayerState p) -> settledCredits.get(p.participantId())).reversed()
            .thenComparingInt(PlayerState::repeatYears)
            .thenComparingInt(p -> turnOrderRanks.get(p.participantId()))
            .thenComparingInt(PlayerState::playerNumber))
        .toList();

    int nextRank = (int) players.stream()
        .filter(p -> p.enrollmentStatus() == EnrollmentStatus.GRADUATED)
        .count() + 1;

    Map<UUID, Integer> assignedRanks = new HashMap<>();
    for (PlayerState graduate : newGraduates) {
      assignedRanks.put(graduate.participantId(), nextRank);
      nextRank++;
    }

    List<PlayerState> updatedPlayers = new ArrayList<>(players.size());
    for (PlayerState player : players) {
      if (player.enrollmentStatus() == EnrollmentStatus.GRADUATED
          || player.lastAssessmentMonth() >= month) {
        updatedPlayers.add(player);
        continue;
      }

      int totalCredits = settledCredits.get(player.participantId());
      int rankForGraduate = assignedRanks.getOrDefault(player.participantId(), 0);
      StudentStatus beforeGrad = new StudentStatus(
          totalCredits, player.repeatYears(), player.enrollmentStatus(), 0, player.lastAssessmentMonth());
      StudentStatus afterGrad = graduationService.assess(
          beforeGrad, new AssessmentContext(month, player.hasReachedGoal(), rankForGraduate));

      updatedPlayers.add(new PlayerState(
          player.participantId(),
          player.playerNumber(),
          player.loginName(),
          player.displayName(),
          player.squareId(),
          afterGrad.credits(),
          player.academic(),
          player.connections(),
          moneyAfterFee.get(player.participantId()),
          player.cpu(),
          player.circleMember(),
          afterGrad.enrollment(),
          afterGrad.repeatYears(),
          player.hasReachedGoal(),
          player.firstGoalMonth(),
          afterGrad.graduationRank(),
          player.worst(),
          month,
          0, 0, 0, 0));
    }

    return new SemesterOutcome(List.copyOf(updatedPlayers), List.copyOf(records));
  }

  private List<PlayerState> collectAnnualFeesForYearStart(List<PlayerState> players) {
    List<PlayerState> result = new ArrayList<>(players.size());
    for (PlayerState player : players) {
      if (player.enrollmentStatus() == EnrollmentStatus.GRADUATED) {
        result.add(player);
        continue;
      }
      MonthlyActionService.StudentStatus beforeFee = new MonthlyActionService.StudentStatus(
          player.academic(), player.connections(), player.money(), player.circleMember());
      MonthlyActionService.FeeResult feeResult = monthlyActionService.collectAnnualFee(beforeFee);
      result.add(new PlayerState(
          player.participantId(),
          player.playerNumber(),
          player.loginName(),
          player.displayName(),
          player.squareId(),
          player.credits(),
          feeResult.status().academic(),
          feeResult.status().connections(),
          feeResult.status().money(),
          player.cpu(),
          feeResult.status().circleMember(),
          player.enrollmentStatus(),
          player.repeatYears(),
          player.hasReachedGoal(),
          player.firstGoalMonth(),
          player.graduationRank(),
          player.worst(),
          player.lastAssessmentMonth(),
          player.intensiveCourses(),
          player.nextPassRateBonus(),
          player.nextPastExams(),
          player.nextDropCourses()));
    }
    return List.copyOf(result);
  }

  private static List<PlayerState> markRemainingAsWorst(List<PlayerState> players) {
    List<PlayerState> updated = new ArrayList<>(players.size());
    for (PlayerState player : players) {
      if (player.enrollmentStatus() == EnrollmentStatus.GRADUATED) {
        updated.add(player);
      } else {
        updated.add(new PlayerState(
            player.participantId(),
            player.playerNumber(),
            player.loginName(),
            player.displayName(),
            player.squareId(),
            player.credits(),
            player.academic(),
            player.connections(),
            player.money(),
            player.cpu(),
            player.circleMember(),
            player.enrollmentStatus(),
            player.repeatYears(),
            player.hasReachedGoal(),
            player.firstGoalMonth(),
            0,
            true,
            player.lastAssessmentMonth(),
            player.intensiveCourses(),
            player.nextPassRateBonus(),
            player.nextPastExams(),
            player.nextDropCourses()));
      }
    }
    return List.copyOf(updated);
  }

  private static boolean isSemesterAssessmentMonth(int month) {
    return month % MovementService.SEMESTER_INTERVAL_MONTHS == 0;
  }

  private static boolean isAnnualFeeMonth(int month) {
    return month > 1 && (month - 1) % MONTHS_PER_ACADEMIC_YEAR == 0;
  }

  private MonthlyAction chooseCpuAction() {
    MonthlyAction[] actions = MonthlyAction.values();
    return actions[random.nextInt(actions.length)];
  }

  private static boolean isCurrentPlayerCpu(GameState state) {
    return findPlayerByNumber(state, state.currentPlayerNumber()).cpu();
  }

  private static GameTurnState toGameTurnState(GameState state) {
    Map<UUID, PlayerState> byId = new HashMap<>();
    for (PlayerState player : state.players()) {
      byId.put(player.participantId(), player);
    }
    List<PlayerMoveState> orderedMoves = new ArrayList<>(state.turnOrder().size());
    for (UUID id : state.turnOrder()) {
      PlayerState player = byId.get(id);
      orderedMoves.add(new PlayerMoveState(
          player.playerNumber(),
          player.squareId(),
          player.enrollmentStatus(),
          player.hasReachedGoal(),
          player.firstGoalMonth()));
    }
    return new GameTurnState(state.status(), state.month(), state.currentPlayerNumber(), orderedMoves);
  }

  private static int findFirstActivePlayerNumber(List<UUID> turnOrder, List<PlayerState> players) {
    Map<UUID, PlayerState> byId = new HashMap<>();
    for (PlayerState player : players) {
      byId.put(player.participantId(), player);
    }
    for (UUID participantId : turnOrder) {
      PlayerState player = byId.get(participantId);
      if (player != null && player.enrollmentStatus() != EnrollmentStatus.GRADUATED) {
        return player.playerNumber();
      }
    }
    throw new IllegalStateException("未卒業の参加者が見つかりません");
  }

  private static Optional<PlayerState> findHumanParticipant(GameState state, String loginName) {
    return state.players().stream()
        .filter(p -> !p.cpu() && loginName.equals(p.loginName()))
        .findFirst();
  }

  private static PlayerState findPlayerByNumber(GameState state, int playerNumber) {
    return state.players().stream()
        .filter(p -> p.playerNumber() == playerNumber)
        .findFirst()
        .orElseThrow(() -> new IllegalStateException("指定されたplayerNumberが見つかりません: " + playerNumber));
  }

  private static List<PlayerState> replacePlayer(List<PlayerState> players, PlayerState updated) {
    List<PlayerState> next = new ArrayList<>(players.size());
    for (PlayerState player : players) {
      if (player.participantId().equals(updated.participantId())) {
        next.add(updated);
      } else {
        next.add(player);
      }
    }
    return List.copyOf(next);
  }

  private static String formatStepSummary(TurnStepSummary step) {
    StringBuilder sb = new StringBuilder();
    sb.append(step.displayName())
        .append(": ")
        .append(actionLabel(step.action()));
    if (step.circleRejected()) {
      sb.append("(部費不足で入部不可)");
    }
    sb.append(", 出目").append(step.rolledNumber())
        .append(" (マス").append(step.movedFrom()).append("→").append(step.movedTo()).append(")");
    if (step.landingEventType() == LandingEventType.EVENT) {
      sb.append(step.exchangeSucceeded() ? "[交流成功+1]" : "[交流失敗]");
    } else if (step.landingEventType() == LandingEventType.GOAL) {
      sb.append("[ゴール到達!]");
    } else if (step.happeningMessage() != null) {
      sb.append("[ハプニング: ").append(step.happeningMessage()).append("]");
    }
    if (step.squareEffectMessage() != null) {
      sb.append("[").append(step.squareEffectMessage()).append("]");
    }
    return sb.toString();
  }

  private static String buildSummaryMessage(List<String> events) {
    if (events.size() <= MAX_SUMMARY_EVENTS) {
      return String.join(" / ", events);
    }
    int omitted = events.size() - SUMMARY_HEAD_EVENTS - SUMMARY_TAIL_EVENTS;
    List<String> compact = new ArrayList<>(SUMMARY_HEAD_EVENTS + 1 + SUMMARY_TAIL_EVENTS);
    compact.addAll(events.subList(0, SUMMARY_HEAD_EVENTS));
    compact.add("…(途中 " + omitted + " 件のCPU進行・決算を省略)…");
    compact.addAll(events.subList(events.size() - SUMMARY_TAIL_EVENTS, events.size()));
    return String.join(" / ", compact);
  }

  private static String actionLabel(MonthlyAction action) {
    return switch (action) {
      case STUDY -> "勉強";
      case CIRCLE -> "サークル";
      case PART_TIME -> "アルバイト";
    };
  }
}
