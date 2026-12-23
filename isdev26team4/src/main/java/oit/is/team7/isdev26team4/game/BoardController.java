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
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import oit.is.team7.isdev26team4.event.MonthlyActionService.MonthlyAction;
import oit.is.team7.isdev26team4.exam.SemesterExamService;
import oit.is.team7.isdev26team4.game.GameRepository.AssessmentRecord;
import oit.is.team7.isdev26team4.game.GameRepository.AssessmentResult;
import oit.is.team7.isdev26team4.game.GameRepository.GameState;
import oit.is.team7.isdev26team4.game.GameRepository.PlayerState;
import oit.is.team7.isdev26team4.game.MovementService.GameStatus;
import oit.is.team7.isdev26team4.game.TurnService.TurnExecutionResult;
import oit.is.team7.isdev26team4.result.GraduationService;
import oit.is.team7.isdev26team4.result.GraduationService.EnrollmentStatus;

@Controller
public class BoardController {

  private static final int MIN_SQUARE_ID = 1;
  private static final int MIN_PLAYER_ID = 1;
  private static final int MAX_PLAYER_ID = 4;
  private static final List<String> PLAYER_COLORS = List.of("#e53e3e", "#3182ce", "#38a169", "#d69e2e");

  /** マスの判子に出す1文字（見た目だけ）。ここにない種類は判子を出さない。 */
  private static final Map<String, String> STAMP_BY_TYPE = Map.of(
      BoardSquare.TYPE_START, "入",
      BoardSquare.TYPE_GOAL, "判",
      BoardSquare.TYPE_EXAM, "試",
      BoardSquare.TYPE_EVENT, "祭",
      BoardSquare.TYPE_STUDY, "講",
      BoardSquare.TYPE_CLUB, "部",
      BoardSquare.TYPE_WORK, "働",
      "HAPPENING", "！");

  /** 中央の飾りなどを画面に置くための表示用データ。linkPath は飾りへつなぐ道（SVG の path、なければ空文字）。 */
  public record LandmarkView(BoardLayout.Landmark landmark, String linkPath) {}

  public record Player(int id, String name, int currentSquareId, String color, boolean isTurn) {}

  /**
   * 全体マップに描く駒1つ分（Issue #67）。x, y は盤面の座標。
   * 同じマスに複数人いるときは、番号が重ならないようマスの中心からずらしてある。viewer は自分の駒。
   */
  public record MinimapPiece(int id, int x, int y, boolean viewer) {}

  /** 全体マップで同じマスの駒をずらす幅（盤面の座標）。駒の半径115＋縁取りが重ならない間隔にする。 */
  static final int MINIMAP_PIECE_GAP = 135;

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
      boolean viewer) {}

  /** 直近半期の科目別決算結果を参加者単位でまとめた表示用データ。 */
  public record AssessmentPlayerSummary(
      int playerNumber,
      String displayName,
      int passedCount,
      int earnedCredits) {}

  private final BoardSquareRepository boardSquareRepository;
  private final ObjectProvider<TurnService> turnServiceProvider;
  private final ObjectProvider<GameRepository> gameRepositoryProvider;

  /** BoardControllerTest 等で盤面プレビューだけを単体生成するためのコンストラクタ。 */
  public BoardController(BoardSquareRepository boardSquareRepository) {
    this(boardSquareRepository, null, null);
  }

  @Autowired
  public BoardController(
      BoardSquareRepository boardSquareRepository,
      ObjectProvider<TurnService> turnServiceProvider,
      ObjectProvider<GameRepository> gameRepositoryProvider) {
    if (boardSquareRepository == null) {
      throw new IllegalArgumentException("盤面マスリポジトリは必須です");
    }
    this.boardSquareRepository = boardSquareRepository;
    this.turnServiceProvider = turnServiceProvider;
    this.gameRepositoryProvider = gameRepositoryProvider;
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
        new Player(4, "プレイヤー4", clamp(p4Pos, MIN_SQUARE_ID, maxSquareId), PLAYER_COLORS.get(3), activeTurn == 4)
    );

    Player currentTurn = players.get(activeTurn - 1);

    addBoardAttributes(model, squares, activeTurn, currentTurn.currentSquareId());
    model.addAttribute("players", players);
    model.addAttribute("minimapPieces", buildMinimapPieces(players, squares, activeTurn));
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

  @PostMapping("/games/{gameId}/turns")
  public String submitTurn(
      @PathVariable("gameId") UUID gameId,
      @RequestParam(name = "action", required = false) String actionParam,
      @RequestParam(name = "requestId", required = false) String requestId,
      @RequestParam(name = "version", required = false) Long version,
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
      result = turnService.executeTurn(gameId, loginName, action, requestId.trim(), version);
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
    }
    return "redirect:/games/" + gameId;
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

    addBoardAttributes(model, squares, viewer.playerNumber(), clamp(viewer.squareId(), MIN_SQUARE_ID, maxSquareId));
    model.addAttribute("players", players);
    model.addAttribute("minimapPieces", buildMinimapPieces(players, squares, viewer.playerNumber()));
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
          player.playerNumber(), player.displayName(), passedCount, earnedCredits));
    }
    return List.copyOf(summaries);
  }

  /**
   * 盤面の描画に使う値をまとめて Model に入れる（Issue #67）。
   * viewerPlayerNumber は、カメラが最初に中心にする駒（試合では閲覧者、プレビューでは手番の駒）。
   * viewerSquareId は、その駒がいるマス（右の「いまいる場所」に表示する）。
   */
  private void addBoardAttributes(Model model, List<BoardSquare> squares, int viewerPlayerNumber, int viewerSquareId) {
    BoardLayout layout = boardSquareRepository.getLayout();
    Map<Integer, BoardSquare> byId = new HashMap<>();
    for (BoardSquare square : squares) {
      byId.put(square.id(), square);
    }

    List<LandmarkView> landmarks = new ArrayList<>();
    for (BoardLayout.Landmark landmark : layout.landmarks()) {
      BoardSquare from = byId.get(landmark.linkFrom());
      landmarks.add(new LandmarkView(landmark, from == null ? "" : buildLinkPath(from, landmark)));
    }

    // 留年者が周回するマス（91〜最後のマス）は輪として閉じた道を描く
    List<BoardSquare> loop = squares.stream()
        .filter(s -> s.id() >= MovementService.REMEDIAL_LOOP_START)
        .toList();

    model.addAttribute("squares", squares);
    model.addAttribute("trackPoints", buildTrackPoints(squares));
    boolean hasLoop = loop.size() >= 3;
    // 輪がある盤面では、本線は輪の入口（91）までにして、輪と二重に描かない
    List<BoardSquare> mainLine = hasLoop
        ? squares.stream().filter(s -> s.id() <= MovementService.REMEDIAL_LOOP_START).toList()
        : squares;
    model.addAttribute("trackPath", buildSmoothPath(mainLine, false));
    model.addAttribute("loopPath", hasLoop ? buildSmoothPath(loop, true) : "");
    model.addAttribute("boardWidth", layout.width());
    model.addAttribute("boardHeight", layout.height());
    model.addAttribute("areas", layout.areas());
    model.addAttribute("landmarks", landmarks);
    model.addAttribute("stampByType", STAMP_BY_TYPE);
    model.addAttribute("viewerPlayerNumber", viewerPlayerNumber);
    model.addAttribute("viewerSquare", byId.get(viewerSquareId));
    model.addAttribute("viewerAreaName", layout.areas().stream()
        .filter(a -> a.from() <= viewerSquareId && viewerSquareId <= a.to())
        .map(BoardLayout.Area::name)
        .findFirst()
        .orElse(""));
    model.addAttribute("requiredCredits", GraduationService.REQUIRED_CREDITS);
  }

  /**
   * マスの中心を通るなめらかな道を SVG の path で返す（Catmull-Rom 曲線を3次ベジェに直したもの）。
   * closed が true なら、最後のマスから最初のマスへ戻って閉じる。
   */
  /**
   * 全体マップの駒の位置を決める。同じマスに2人なら左右、3〜4人なら2×2に並べ、番号が重ならないようにする。
   * 自分の駒はほかの駒の下に隠れないよう、リストの最後に置く（最後に描く）。
   */
  static List<MinimapPiece> buildMinimapPieces(List<Player> players, List<BoardSquare> squares, int viewerPlayerNumber) {
    Map<Integer, BoardSquare> byId = new HashMap<>();
    for (BoardSquare square : squares) {
      byId.put(square.id(), square);
    }
    Map<Integer, List<Player>> bySquare = players.stream()
        .collect(Collectors.groupingBy(Player::currentSquareId));
    List<MinimapPiece> pieces = new ArrayList<>();
    MinimapPiece viewerPiece = null;
    for (Player player : players) {
      BoardSquare square = byId.get(player.currentSquareId());
      if (square == null) {
        continue;
      }
      List<Player> sameSquare = bySquare.get(player.currentSquareId());
      int index = sameSquare.indexOf(player);
      int dx = 0;
      int dy = 0;
      if (sameSquare.size() == 2) {
        dx = index == 0 ? -MINIMAP_PIECE_GAP : MINIMAP_PIECE_GAP;
      } else if (sameSquare.size() > 2) {
        dx = index % 2 == 0 ? -MINIMAP_PIECE_GAP : MINIMAP_PIECE_GAP;
        dy = index < 2 ? -MINIMAP_PIECE_GAP : MINIMAP_PIECE_GAP;
      }
      boolean viewer = player.id() == viewerPlayerNumber;
      MinimapPiece piece = new MinimapPiece(player.id(), square.x() + dx, square.y() + dy, viewer);
      if (viewer) {
        viewerPiece = piece;
      } else {
        pieces.add(piece);
      }
    }
    if (viewerPiece != null) {
      pieces.add(viewerPiece);
    }
    return List.copyOf(pieces);
  }

  static String buildSmoothPath(List<BoardSquare> squares, boolean closed) {
    int n = squares.size();
    if (n == 0) {
      return "";
    }
    StringBuilder d = new StringBuilder("M").append(squares.get(0).x()).append(',').append(squares.get(0).y());
    int segments = closed ? n : n - 1;
    for (int i = 0; i < segments; i++) {
      BoardSquare p0 = pointAt(squares, i - 1, closed);
      BoardSquare p1 = pointAt(squares, i, closed);
      BoardSquare p2 = pointAt(squares, i + 1, closed);
      BoardSquare p3 = pointAt(squares, i + 2, closed);
      long c1x = Math.round(p1.x() + (p2.x() - p0.x()) / 6.0);
      long c1y = Math.round(p1.y() + (p2.y() - p0.y()) / 6.0);
      long c2x = Math.round(p2.x() - (p3.x() - p1.x()) / 6.0);
      long c2y = Math.round(p2.y() - (p3.y() - p1.y()) / 6.0);
      d.append(" C").append(c1x).append(',').append(c1y)
          .append(' ').append(c2x).append(',').append(c2y)
          .append(' ').append(p2.x()).append(',').append(p2.y());
    }
    return d.toString();
  }

  /** 曲線の計算で使う前後のマス。開いた道の端では端のマスをくり返す。 */
  private static BoardSquare pointAt(List<BoardSquare> squares, int index, boolean closed) {
    int n = squares.size();
    if (closed) {
      return squares.get(Math.floorMod(index, n));
    }
    return squares.get(Math.max(0, Math.min(n - 1, index)));
  }

  /** マスから飾りの縁まで、少し曲がった道を引く。 */
  private static String buildLinkPath(BoardSquare from, BoardLayout.Landmark landmark) {
    double dx = landmark.x() - from.x();
    double dy = landmark.y() - from.y();
    double tx = dx == 0 ? Double.MAX_VALUE : (landmark.width() / 2.0) / Math.abs(dx);
    double ty = dy == 0 ? Double.MAX_VALUE : (landmark.height() / 2.0) / Math.abs(dy);
    double t = Math.min(1.0, Math.min(tx, ty));
    long ex = Math.round(landmark.x() - dx * t);
    long ey = Math.round(landmark.y() - dy * t);
    long qx = Math.round((from.x() + ex) / 2.0 + dy * .15);
    long qy = Math.round((from.y() + ey) / 2.0 - dx * .15);
    return "M" + from.x() + "," + from.y() + " Q" + qx + "," + qy + " " + ex + "," + ey;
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
