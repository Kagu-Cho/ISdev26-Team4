package oit.is.team7.isdev26team4.game;

import jakarta.servlet.http.HttpServletResponse;
import java.security.Principal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import oit.is.team7.isdev26team4.event.MonthlyActionService.MonthlyAction;
import oit.is.team7.isdev26team4.event.SseEventHub;
import oit.is.team7.isdev26team4.exam.SemesterExamService;
import oit.is.team7.isdev26team4.game.GameRepository.AssessmentRecord;
import oit.is.team7.isdev26team4.game.GameRepository.AssessmentResult;
import oit.is.team7.isdev26team4.game.GameRepository.GameState;
import oit.is.team7.isdev26team4.game.GameRepository.PlayerState;
import oit.is.team7.isdev26team4.game.MovementService.GameStatus;
import oit.is.team7.isdev26team4.game.TurnService.TurnExecutionResult;
import oit.is.team7.isdev26team4.result.GraduationService.EnrollmentStatus;

@Controller
public class BoardController {

  private static final int MIN_SQUARE_ID = 1;
  private static final int MIN_PLAYER_ID = 1;
  private static final int MAX_PLAYER_ID = 4;
  private static final List<String> PLAYER_COLORS = List.of("#e53e3e", "#3182ce", "#38a169", "#d69e2e");

  public record Player(int id, String name, int currentSquareId, String color, boolean isTurn) {
  }

  /** 実試合表示（/games/{gameId}）で各参加者の詳細ステータスを表示するためのビューモデル。 */
  public record GamePlayerView(
      int playerNumber,
      String displayName,
      int currentSquareId,
      int credits,
      int academic,
      int connections,
      int money,
      boolean cpu,
      boolean circleMember,
      String enrollmentStatusLabel,
      int repeatYears,
      boolean hasReachedGoal,
      int firstGoalMonth,
      int graduationRank,
      boolean worst,
      String color,
      boolean isTurn,
      boolean viewer) {
  }

  /** 直近半期の科目別決算結果を参加者単位でまとめた表示用データ。 */
  public record AssessmentPlayerSummary(
      int playerNumber,
      String displayName,
      int passedCount,
      int courseCount,
    int earnedCredits) {
    }

  private final BoardSquareRepository boardSquareRepository;
  private final ObjectProvider<TurnService> turnServiceProvider;
  private final ObjectProvider<GameRepository> gameRepositoryProvider;
  private final ObjectProvider<SseEventHub> sseEventHubProvider;

  /** BoardControllerTest 等で盤面プレビューだけを単体生成するためのコンストラクタ。 */
  public BoardController(BoardSquareRepository boardSquareRepository) {
    this(boardSquareRepository, null, null, null);
  }

  /** 既存のコントローラ単体テストで使う依存Provider互換コンストラクタ。 */
  public BoardController(
      BoardSquareRepository boardSquareRepository,
      ObjectProvider<TurnService> turnServiceProvider,
      ObjectProvider<GameRepository> gameRepositoryProvider) {
    this(boardSquareRepository, turnServiceProvider, gameRepositoryProvider, null);
  }

  @Autowired
  public BoardController(
      BoardSquareRepository boardSquareRepository,
      ObjectProvider<TurnService> turnServiceProvider,
      ObjectProvider<GameRepository> gameRepositoryProvider,
      ObjectProvider<SseEventHub> sseEventHubProvider) {
    if (boardSquareRepository == null) {
      throw new IllegalArgumentException("盤面マスリポジトリは必須です");
    }
    this.boardSquareRepository = boardSquareRepository;
    this.turnServiceProvider = turnServiceProvider;
    this.gameRepositoryProvider = gameRepositoryProvider;
    this.sseEventHubProvider = sseEventHubProvider;
  }

  @GetMapping("/game")
  public String game(
      @RequestParam(name = "p1Pos", defaultValue = "1") int p1Pos,
      @RequestParam(name = "p2Pos", defaultValue = "1") int p2Pos,
      @RequestParam(name = "p3Pos", defaultValue = "1") int p3Pos,
      @RequestParam(name = "p4Pos", defaultValue = "1") int p4Pos,
      @RequestParam(name = "turnPlayer", defaultValue = "1") int turnPlayer,
      Model model) {

    // 移動判定側（MovementService）と同じ共通窓口から盤面マス一覧と最大マスIDを取得する
    List<BoardSquare> squares = boardSquareRepository.findAll();
    int maxSquareId = boardSquareRepository.getMaxSquareId();
    int activeTurn = clamp(turnPlayer, MIN_PLAYER_ID, MAX_PLAYER_ID);

    List<Player> players = List.of(
        new Player(1, "プレイヤー1", clamp(p1Pos, MIN_SQUARE_ID, maxSquareId), PLAYER_COLORS.get(0), activeTurn == 1),
        new Player(2, "プレイヤー2", clamp(p2Pos, MIN_SQUARE_ID, maxSquareId), PLAYER_COLORS.get(1), activeTurn == 2),
        new Player(3, "プレイヤー3", clamp(p3Pos, MIN_SQUARE_ID, maxSquareId), PLAYER_COLORS.get(2), activeTurn == 3),
        new Player(4, "プレイヤー4", clamp(p4Pos, MIN_SQUARE_ID, maxSquareId), PLAYER_COLORS.get(3), activeTurn == 4));

    Player currentTurn = players.get(activeTurn - 1);

    model.addAttribute("squares", squares);
    model.addAttribute("trackPoints", buildTrackPoints(squares));
    model.addAttribute("players", players);
    model.addAttribute("currentTurnPlayer", currentTurn);
    model.addAttribute("isGameMode", false);

    return "game";
  }

  @GetMapping("/games/{gameId}")
  public String showGame(
      @PathVariable("gameId") UUID gameId,
      Principal principal,
      Model model) {
    String loginName = requireLoginName(principal);
    populateGameBoard(gameId, loginName, model);
    return "game";
  }

  @GetMapping("/games/{gameId}/events")
  public SseEmitter gameEvents(
      @PathVariable("gameId") UUID gameId,
      @RequestParam(name = "knownVersion") long knownVersion,
      Principal principal) {
    String loginName = requireLoginName(principal);
    if (knownVersion < 0) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "versionが不正です");
    }
    GameRepository repository = requireGameRepository();
    GameState state = repository.findById(gameId)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "試合が見つかりません"));
    boolean isParticipant = state.players().stream()
        .anyMatch(player -> !player.cpu() && loginName.equals(player.loginName()));
    if (!isParticipant) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "この試合の参加者ではありません");
    }

    SseEventHub hub = sseEventHubProvider == null ? null : sseEventHubProvider.getIfAvailable();
    if (hub == null) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "SSE配信を利用できません");
    }
    String key = gameEventKey(gameId);
    SseEmitter emitter = hub.subscribe(key);
    GameState latestState = repository.findById(gameId)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "試合が見つかりません"));
    if (latestState.version() > knownVersion) {
      hub.publishUpdate(key);
    }
    return emitter;
  }

  @PostMapping("/games/{gameId}/turns")
  public String submitTurn(
      @PathVariable("gameId") UUID gameId,
      @RequestParam(name = "action", required = false) String actionParam,
      @RequestParam(name = "requestId", required = false) String requestId,
      @RequestParam(name = "version", required = false) Long version,
      @RequestParam(name = "intensiveCourses", defaultValue = "0") int intensiveCourses,
      Principal principal,
      Model model,
      HttpServletResponse response,
      RedirectAttributes redirectAttributes) {
    String loginName = requireLoginName(principal);
    MonthlyAction action = parseAction(actionParam);
    if (requestId == null || requestId.isBlank()
        || requestId.trim().length() > TurnService.MAX_REQUEST_ID_LENGTH
        || version == null || version < 0) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "リクエストIDとversionが不正です");
    }

    TurnService turnService = requireTurnService();
    TurnExecutionResult result;
    try {
      result = turnService.executeTurn(gameId, loginName, action, requestId.trim(), version, intensiveCourses);
    } catch (ResponseStatusException ex) {
      if (ex.getStatusCode().value() == HttpStatus.CONFLICT.value()) {
        populateGameBoard(gameId, loginName, model);
        String errorMessage = (ex.getReason() != null && !ex.getReason().isBlank())
            ? ex.getReason()
            : "他の操作と競合したため処理を完了できませんでした。最新状態を確認してください";
        model.addAttribute("turnErrorMessage", errorMessage);
        response.setStatus(HttpStatus.CONFLICT.value());
        return "game";
      }
      throw ex;
    }

    if (result.idempotentReplay()) {
      redirectAttributes.addFlashAttribute("turnMessage", "すでに処理済みの操作です: " + result.summaryMessage());
    } else {
      redirectAttributes.addFlashAttribute("turnMessage", result.summaryMessage());
      SseEventHub hub = sseEventHubProvider == null ? null : sseEventHubProvider.getIfAvailable();
      if (hub != null) {
        hub.publishUpdate(gameEventKey(gameId));
      }
    }
    return "redirect:/games/" + gameId;
  }

  private static String gameEventKey(UUID gameId) {
    return "game:" + gameId;
  }

  private void populateGameBoard(UUID gameId, String loginName, Model model) {
    GameRepository gameRepository = requireGameRepository();

    GameState state = gameRepository.findById(gameId)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "試合が見つかりません"));

    PlayerState viewer = state.players().stream()
        .filter(p -> !p.cpu() && loginName.equals(p.loginName()))
        .findFirst()
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "この試合の参加者ではありません"));

    List<BoardSquare> squares = boardSquareRepository.findAll();
    int maxSquareId = boardSquareRepository.getMaxSquareId();

    List<Player> players = new ArrayList<>(state.players().size());
    List<GamePlayerView> gamePlayers = new ArrayList<>(state.players().size());
    Player currentTurnPlayer = null;
    PlayerState activePlayerState = null;

    for (PlayerState p : state.players()) {
      String color = colorForPlayerNumber(p.playerNumber());
      int displaySquareId = clamp(p.squareId(), MIN_SQUARE_ID, maxSquareId);
      boolean isTurn = state.status() == GameStatus.PLAYING && p.playerNumber() == state.currentPlayerNumber();

      Player boardPlayer = new Player(p.playerNumber(), p.displayName(), displaySquareId, color, isTurn);
      players.add(boardPlayer);
      if (isTurn) {
        currentTurnPlayer = boardPlayer;
        activePlayerState = p;
      }

      gamePlayers.add(new GamePlayerView(
          p.playerNumber(),
          p.displayName(),
          displaySquareId,
          p.credits(),
          p.academic(),
          p.connections(),
          p.money(),
          p.cpu(),
          p.circleMember(),
          enrollmentLabel(p.enrollmentStatus()),
          p.repeatYears(),
          p.hasReachedGoal(),
          p.firstGoalMonth(),
          p.graduationRank(),
          p.worst(),
          color,
          isTurn,
          p.participantId().equals(viewer.participantId())));
    }

    if (currentTurnPlayer == null) {
      String label = state.status() == GameStatus.WAITING ? "開始待機中" : "試合終了";
      currentTurnPlayer = new Player(0, label, MIN_SQUARE_ID, "#4a5568", false);
    }

    boolean isFinished = state.status() == GameStatus.FINISHED;
    boolean isWaiting = state.status() == GameStatus.WAITING;
    boolean canTakeTurn = state.status() == GameStatus.PLAYING
        && activePlayerState != null
        && !activePlayerState.cpu()
        && activePlayerState.enrollmentStatus() != EnrollmentStatus.GRADUATED
        && viewer.participantId().equals(activePlayerState.participantId());

    int latestAssessmentMonth = state.players().stream()
        .mapToInt(PlayerState::lastAssessmentMonth)
        .max()
        .orElse(0);
    List<AssessmentPlayerSummary> latestAssessmentSummaries = latestAssessmentMonth > 0
        ? summarizeAssessments(gameRepository.findAssessmentResults(gameId, latestAssessmentMonth), state.players())
        : List.of();

    model.addAttribute("squares", squares);
    model.addAttribute("trackPoints", buildTrackPoints(squares));
    model.addAttribute("players", players);
    model.addAttribute("currentTurnPlayer", currentTurnPlayer);
    model.addAttribute("isGameMode", true);
    model.addAttribute("gameId", state.gameId());
    model.addAttribute("gameStatus", state.status());
    model.addAttribute("gameMonth", state.month());
    model.addAttribute("gameVersion", state.version());
    model.addAttribute("requestId", UUID.randomUUID().toString());
    model.addAttribute("gamePlayers", gamePlayers);
    model.addAttribute("canTakeTurn", canTakeTurn);
    model.addAttribute("isFinished", isFinished);
    model.addAttribute("isWaiting", isWaiting);
    model.addAttribute("coursesPerSemester", SemesterExamService.COURSES_PER_SEMESTER);
    // 集中講義の選択欄は、半期判定がある月の自分の手番だけ表示する
    model.addAttribute("showIntensiveChoice",
        canTakeTurn && state.month() % MovementService.SEMESTER_INTERVAL_MONTHS == 0);
    model.addAttribute("intensiveCourseFee", SemesterExamService.INTENSIVE_COURSE_FEE);
    model.addAttribute("maxIntensiveCourses", SemesterExamService.MAX_INTENSIVE_COURSES);
    model.addAttribute("latestAssessmentMonth", latestAssessmentMonth);
    model.addAttribute("latestAssessmentSummaries", latestAssessmentSummaries);
  }

  private GameRepository requireGameRepository() {
    GameRepository repository = gameRepositoryProvider == null ? null : gameRepositoryProvider.getIfAvailable();
    if (repository == null) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "試合リポジトリを利用できません");
    }
    return repository;
  }

  private TurnService requireTurnService() {
    TurnService turnService = turnServiceProvider == null ? null : turnServiceProvider.getIfAvailable();
    if (turnService == null) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "ゲーム進行サービスを利用できません");
    }
    return turnService;
  }

  private static String requireLoginName(Principal principal) {
    if (principal == null || principal.getName() == null || principal.getName().isBlank()) {
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "ログインが必要です");
    }
    return principal.getName();
  }

  private static MonthlyAction parseAction(String actionParam) {
    if (actionParam == null || actionParam.isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "月次行動を指定してください");
    }
    try {
      return MonthlyAction.valueOf(actionParam.trim());
    } catch (IllegalArgumentException ex) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "不正な月次行動です: " + actionParam, ex);
    }
  }

  private static List<AssessmentPlayerSummary> summarizeAssessments(
      List<AssessmentRecord> records, List<PlayerState> players) {
    Map<UUID, List<AssessmentRecord>> byPlayer = new HashMap<>();
    for (AssessmentRecord record : records) {
      byPlayer.computeIfAbsent(record.participantId(), id -> new ArrayList<>()).add(record);
    }
    List<AssessmentPlayerSummary> summaries = new ArrayList<>();
    for (PlayerState player : players) {
      List<AssessmentRecord> playerRecords = byPlayer.get(player.participantId());
      if (playerRecords == null || playerRecords.isEmpty()) {
        continue;
      }
      int passedCount = 0;
      int earnedCredits = 0;
      for (AssessmentRecord record : playerRecords) {
        if (record.result() == AssessmentResult.PASSED) {
          passedCount++;
        }
        earnedCredits += record.earnedCredits();
      }
      summaries.add(new AssessmentPlayerSummary(
          player.playerNumber(), player.displayName(), passedCount, playerRecords.size(), earnedCredits));
    }
    return List.copyOf(summaries);
  }

  private static String buildTrackPoints(List<BoardSquare> squares) {
    return squares.stream()
        .map(s -> s.x() + "," + s.y())
        .collect(Collectors.joining(" "));
  }

  private static String colorForPlayerNumber(int playerNumber) {
    int index = clamp(playerNumber, MIN_PLAYER_ID, MAX_PLAYER_ID) - 1;
    return PLAYER_COLORS.get(index);
  }

  private static String enrollmentLabel(EnrollmentStatus status) {
    return switch (status) {
      case ENROLLED -> "在学中";
      case REMEDIAL -> "留年(補講)";
      case GRADUATED -> "卒業";
    };
  }

  private static int clamp(int value, int min, int max) {
    return Math.max(min, Math.min(max, value));
  }
}
