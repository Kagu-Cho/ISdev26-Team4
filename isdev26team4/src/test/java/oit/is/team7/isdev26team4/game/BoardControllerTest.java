package oit.is.team7.isdev26team4.game;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.when;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.ui.ConcurrentModel;
import org.springframework.ui.Model;
import org.springframework.web.server.ResponseStatusException;
import oit.is.team7.isdev26team4.event.MonthlyActionService.MonthlyAction;
import oit.is.team7.isdev26team4.game.GameRepository.GameState;
import oit.is.team7.isdev26team4.game.GameRepository.PlayerState;
import oit.is.team7.isdev26team4.game.MovementService.GameStatus;
import oit.is.team7.isdev26team4.result.GraduationService.EnrollmentStatus;

@WebMvcTest(BoardController.class)
@Import(BoardSquareRepository.class)
@AutoConfigureMockMvc(addFilters = false)
class BoardControllerTest {

  /** 盤面の大きさと座標は board/board-layout.json の値で確かめる（Issue #67）。 */
  private static final BoardLayout LAYOUT = BoardLayout.loadDefault();
  private static final Pattern SQUARE_NODE_PATTERN = Pattern.compile("class=\"square-node[^\"]*\"");

  @Autowired
  private MockMvc mockMvc;

  @MockitoBean
  private GameRepository gameRepository;

  @MockitoBean
  private TurnService turnService;

  private static PlayerState player(int number, String name) {
    return new PlayerState(UUID.randomUUID(), number, name, name, 1, 0, 0, 0, 0, false, false,
        EnrollmentStatus.ENROLLED, 0, false, 0, 0, false, 0);
  }

  @Test
  void boardRefreshesOnlyWhileWaitingForAnotherPlayer() throws Exception {
    UUID id = UUID.randomUUID();
    PlayerState alice = player(1, "alice");
    PlayerState bob = player(2, "bob");
    List<UUID> order = List.of(alice.participantId(), bob.participantId());
    List<PlayerState> players = List.of(alice, bob);
    when(gameRepository.findById(id)).thenReturn(Optional.of(
        new GameState(id, GameStatus.PLAYING, 1, 1, order, players, 1)));

    mockMvc.perform(get("/games/{id}", id).principal(() -> "bob"))
        .andExpect(status().isOk())
        .andExpect(content().string(matchesPattern("(?s).*<meta http-equiv=\"refresh\"\\s+content=\"5\">.*")));

    mockMvc.perform(get("/games/{id}", id).principal(() -> "alice"))
        .andExpect(status().isOk())
        .andExpect(content().string(not(containsString("http-equiv=\"refresh\""))))
        .andExpect(content().string(containsString("name=\"requestId\"")))
        .andExpect(content().string(containsString("name=\"version\"")));

    when(gameRepository.findById(id)).thenReturn(Optional.of(
        new GameState(id, GameStatus.FINISHED, 48, 1, order, players, 2)));
    mockMvc.perform(get("/games/{id}", id).principal(() -> "bob"))
        .andExpect(status().isOk())
        .andExpect(content().string(not(containsString("http-equiv=\"refresh\""))))
        .andExpect(content().string(containsString("/games/" + id + "/result")));
  }

  @Test
  void staleTurnRefreshesTheBoardInsteadOfTheSubmissionUrl() throws Exception {
    UUID id = UUID.randomUUID();
    PlayerState alice = player(1, "alice");
    PlayerState bob = player(2, "bob");
    when(gameRepository.findById(id)).thenReturn(Optional.of(new GameState(id, GameStatus.PLAYING,
        1, 2, List.of(alice.participantId(), bob.participantId()), List.of(alice, bob), 2)));
    when(turnService.executeTurn(id, "alice", MonthlyAction.STUDY, "old", 1L))
        .thenThrow(new ResponseStatusException(HttpStatus.CONFLICT));

    mockMvc.perform(post("/games/{id}/turns", id).principal(() -> "alice")
        .param("action", "STUDY").param("requestId", "old").param("version", "1"))
        .andExpect(status().isConflict())
        .andExpect(content().string(containsString("content=\"5;url=/games/" + id + "\"")));
  }

  @Test
  @DisplayName("#67 AC1: マスが board-layout.json の座標に並び、盤面の大きさも JSON の値になる")
  void boardUsesLayoutJsonCoordinatesAndSize() throws Exception {
    MvcResult result = mockMvc.perform(get("/game"))
        .andExpect(status().isOk())
        .andExpect(model().attribute("boardWidth", LAYOUT.width()))
        .andExpect(model().attribute("boardHeight", LAYOUT.height()))
        .andExpect(content().string(containsString(
            "width: " + LAYOUT.width() + "px; height: " + LAYOUT.height() + "px;")))
        .andReturn();

    @SuppressWarnings("unchecked")
    List<BoardSquare> squares =
        (List<BoardSquare>) result.getModelAndView().getModel().get("squares");
    for (BoardLayout.SquarePosition position : LAYOUT.squares()) {
      BoardSquare square = squares.get(position.id() - 1);
      assertEquals(position.x(), square.x(), "x of square " + position.id());
      assertEquals(position.y(), square.y(), "y of square " + position.id());
    }

    String html = result.getResponse().getContentAsString();
    BoardLayout.SquarePosition first = LAYOUT.squares().get(0);
    BoardLayout.SquarePosition last = LAYOUT.squares().get(LAYOUT.squares().size() - 1);
    assertTrue(html.contains("left: " + first.x() + "px; top: " + first.y() + "px;"), "square 1 position");
    assertTrue(html.contains("left: " + last.x() + "px; top: " + last.y() + "px;"), "square 100 position");
  }

  @Test
  @DisplayName("#67 AC3・AC8: 中央に卒業の飾りがあり、マス100（卒業判定）から道がつながり、各マスに番号が出る")
  void boardShowsGraduationLandmarkLinkAndSquareNumbers() throws Exception {
    BoardLayout.Landmark graduation = LAYOUT.landmarks().get(0);
    MvcResult result = mockMvc.perform(get("/game"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("data-landmark-kind=\"GRADUATION\"")))
        .andExpect(content().string(containsString("<span class=\"landmark-label\">卒業</span>")))
        .andExpect(content().string(containsString("<div class=\"square-name\">卒業判定</div>")))
        .andExpect(content().string(containsString("<div class=\"square-id\">100</div>")))
        .andExpect(content().string(containsString("class=\"track-ring\"")))
        .andExpect(content().string(containsString("class=\"track-link\"")))
        .andReturn();

    @SuppressWarnings("unchecked")
    List<BoardController.LandmarkView> landmarks =
        (List<BoardController.LandmarkView>) result.getModelAndView().getModel().get("landmarks");
    assertEquals(1, landmarks.size());
    assertEquals(graduation, landmarks.get(0).landmark());
    BoardSquare goal = ((List<?>) result.getModelAndView().getModel().get("squares")).stream()
        .map(BoardSquare.class::cast)
        .filter(s -> s.id() == graduation.linkFrom())
        .findFirst()
        .orElseThrow();
    assertEquals("卒業判定", goal.name());
    assertTrue(landmarks.get(0).linkPath().startsWith("M" + goal.x() + "," + goal.y() + " "),
        "link path should start at square " + graduation.linkFrom() + ": " + landmarks.get(0).linkPath());

    // 既存のテストや操作が使う class 名・id は残す
    String html = result.getResponse().getContentAsString();
    assertTrue(html.contains("id=\"board-stage\""));
    assertEquals(100, countMatches(SQUARE_NODE_PATTERN, html));
  }

  @Test
  @DisplayName("#67 AC5: 開始直後に全員がマス1にいても、全体マップの駒は重ならずに4人の番号が読める")
  void minimapSpreadsPiecesOnTheSameSquare() throws Exception {
    BoardSquare start = new BoardSquareRepository().findById(1).orElseThrow();
    MvcResult result = mockMvc.perform(get("/game").param("p1Pos", "1").param("p2Pos", "1")
            .param("p3Pos", "1").param("p4Pos", "1").param("turnPlayer", "2"))
        .andExpect(status().isOk())
        .andReturn();

    @SuppressWarnings("unchecked")
    List<BoardController.MinimapPiece> pieces =
        (List<BoardController.MinimapPiece>) result.getModelAndView().getModel().get("minimapPieces");
    assertEquals(4, pieces.size());
    // 駒どうしの中心は、駒の直径（半径115の2倍）以上離れている
    for (int i = 0; i < pieces.size(); i++) {
      for (int j = i + 1; j < pieces.size(); j++) {
        BoardController.MinimapPiece a = pieces.get(i);
        BoardController.MinimapPiece b = pieces.get(j);
        assertTrue(Math.max(Math.abs(a.x() - b.x()), Math.abs(a.y() - b.y())) >= 230,
            "player " + a.id() + " and " + b.id() + " overlap");
        assertTrue(Math.abs(a.x() - start.x()) <= BoardController.MINIMAP_PIECE_GAP
            && Math.abs(a.y() - start.y()) <= BoardController.MINIMAP_PIECE_GAP);
      }
    }
    // 自分（手番の駒）は最後に描く
    assertEquals(2, pieces.get(3).id());
    assertTrue(pieces.get(3).viewer());

    // 画面にも、4人分の番号が別々の位置で出る
    String html = result.getResponse().getContentAsString();
    // 属性の並び順に頼らず、mm-player の <g> タグから translate の値を取り出す
    Matcher m = Pattern.compile("<g(?=[^>]*class=\"mm-player)[^>]*transform=\"translate\\((\\d+) (\\d+)\\)\"").matcher(html);
    java.util.Set<String> positions = new java.util.HashSet<>();
    while (m.find()) {
      positions.add(m.group(1) + "," + m.group(2));
    }
    assertEquals(4, positions.size(), positions.toString());
    for (int id = 1; id <= 4; id++) {
      assertTrue(html.contains("<text class=\"mm-piece-n\">" + id + "</text>"), "number " + id);
    }
  }

  @Test
  @DisplayName("#67 AC5: 別々のマスにいる駒は、全体マップでもマスの中心に描く")
  void minimapKeepsSinglePieceOnSquareCenter() {
    List<BoardSquare> squares = List.of(
        new BoardSquare(1, 100, 100, "a", BoardSquare.TYPE_START),
        new BoardSquare(2, 500, 100, "b", BoardSquare.TYPE_GOAL));
    List<BoardController.Player> players = List.of(
        new BoardController.Player(1, "p1", 1, "#000", true),
        new BoardController.Player(2, "p2", 2, "#000", false),
        new BoardController.Player(3, "p3", 2, "#000", false));
    List<BoardController.MinimapPiece> pieces = BoardController.buildMinimapPieces(players, squares, 1);
    assertEquals(new BoardController.MinimapPiece(2, 500 - BoardController.MINIMAP_PIECE_GAP, 100, false), pieces.get(0));
    assertEquals(new BoardController.MinimapPiece(3, 500 + BoardController.MINIMAP_PIECE_GAP, 100, false), pieces.get(1));
    assertEquals(new BoardController.MinimapPiece(1, 100, 100, true), pieces.get(2));
  }

  @Test
  @DisplayName("#67: 道の曲線は各マスの中心を通る")
  void smoothPathPassesThroughEverySquare() {
    List<BoardSquare> squares = List.of(
        new BoardSquare(1, 100, 100, "a", BoardSquare.TYPE_START),
        new BoardSquare(2, 300, 120, "b", BoardSquare.TYPE_WORK),
        new BoardSquare(3, 500, 300, "c", BoardSquare.TYPE_GOAL));
    String open = BoardController.buildSmoothPath(squares, false);
    assertTrue(open.startsWith("M100,100 C"), open);
    assertTrue(open.endsWith(" 500,300"), open);
    assertEquals(2, open.split(" C").length - 1);

    String closed = BoardController.buildSmoothPath(squares, true);
    assertEquals(3, closed.split(" C").length - 1);
    assertTrue(closed.endsWith(" 100,100"), closed);
  }

  @Test
  @DisplayName("AC1: 盤面を開いたとき100マス以上のマップと4人の駒、および接続線データが表示される")
  void testBoardDisplaysAtLeast100SquaresAnd4Players() throws Exception {
    MvcResult result = mockMvc.perform(get("/game"))
        .andExpect(status().isOk())
        .andExpect(view().name("game"))
        .andExpect(content().string(not(containsString("http-equiv=\"refresh\""))))
        .andExpect(model().attributeExists("squares", "trackPoints", "players", "currentTurnPlayer"))
        .andExpect(model().attribute("squares", hasSize(100)))
        .andExpect(model().attribute("players", hasSize(4)))
        .andExpect(content().string(containsString("全 <span>100</span> マス")))
        .andExpect(content().string(containsString("data-square-id=\"1\"")))
        .andExpect(content().string(containsString("data-square-id=\"100\"")))
        .andExpect(content().string(containsString("<polyline")))
        .andReturn();

    @SuppressWarnings("unchecked")
    List<BoardSquare> squares =
        (List<BoardSquare>) result.getModelAndView().getModel().get("squares");
    assertNotNull(squares);
    assertEquals(100, squares.size());
    for (int i = 0; i < squares.size(); i++) {
      BoardSquare square = squares.get(i);
      assertEquals(i + 1, square.id());
      assertTrue(square.x() > 0 && square.x() < LAYOUT.width(),
          "square x out of board range: " + square);
      assertTrue(square.y() > 0 && square.y() < LAYOUT.height(),
          "square y out of board range: " + square);
    }

    String trackPoints = (String) result.getModelAndView().getModel().get("trackPoints");
    assertNotNull(trackPoints);
    String[] points = trackPoints.trim().split("\\s+");
    assertEquals(100, points.length);
    for (String point : points) {
      assertTrue(point.matches("\\d+,\\d+"), "invalid point format: " + point);
    }

    String html = result.getResponse().getContentAsString();
    assertEquals(100, countMatches(SQUARE_NODE_PATTERN, html));
  }

  @Test
  @DisplayName("AC2: 異なる位置と手番を与えたとき駒の位置と手番表示が反映される")
  void testBoardReflectsDifferentPositionsAndTurn() throws Exception {
    MvcResult result = mockMvc.perform(get("/game")
            .param("p1Pos", "15")
            .param("p2Pos", "30")
            .param("p3Pos", "55")
            .param("p4Pos", "80")
            .param("turnPlayer", "3"))
        .andExpect(status().isOk())
        .andExpect(view().name("game"))
        .andExpect(model().attributeExists("currentTurnPlayer"))
        .andExpect(content().string(containsString("<span class=\"turn-player-name\">プレイヤー3</span>")))
        .andReturn();

    BoardController.Player currentTurn =
        (BoardController.Player) result.getModelAndView().getModel().get("currentTurnPlayer");
    assertNotNull(currentTurn);
    assertEquals(3, currentTurn.id());
    assertEquals("プレイヤー3", currentTurn.name());
    assertTrue(currentTurn.isTurn());

    @SuppressWarnings("unchecked")
    List<BoardController.Player> players =
        (List<BoardController.Player>) result.getModelAndView().getModel().get("players");
    assertNotNull(players);
    assertEquals(15, players.get(0).currentSquareId());
    assertEquals(30, players.get(1).currentSquareId());
    assertEquals(55, players.get(2).currentSquareId());
    assertEquals(80, players.get(3).currentSquareId());
    assertTrue(players.get(2).isTurn());
    assertFalse(players.get(0).isTurn());
  }

  @Test
  @DisplayName("範囲外の位置・手番パラメータが安全に範囲内へ丸められ表示が整合する")
  void testOutOfRangeParametersAreClampedConsistently() throws Exception {
    MvcResult upperResult = mockMvc.perform(get("/game")
            .param("p1Pos", "0")
            .param("p2Pos", "150")
            .param("p3Pos", "-5")
            .param("p4Pos", "101")
            .param("turnPlayer", "5"))
        .andExpect(status().isOk())
        .andExpect(model().attributeExists("currentTurnPlayer"))
        .andExpect(content().string(containsString("<span class=\"turn-player-name\">プレイヤー4</span>")))
        .andReturn();

    BoardController.Player upperTurn =
        (BoardController.Player) upperResult.getModelAndView().getModel().get("currentTurnPlayer");
    assertNotNull(upperTurn);
    assertEquals(4, upperTurn.id());
    assertTrue(upperTurn.isTurn());

    @SuppressWarnings("unchecked")
    List<BoardController.Player> upperPlayers =
        (List<BoardController.Player>) upperResult.getModelAndView().getModel().get("players");
    assertEquals(1, upperPlayers.get(0).currentSquareId());
    assertEquals(100, upperPlayers.get(1).currentSquareId());
    assertEquals(1, upperPlayers.get(2).currentSquareId());
    assertEquals(100, upperPlayers.get(3).currentSquareId());
    assertFalse(upperPlayers.get(0).isTurn());
    assertFalse(upperPlayers.get(1).isTurn());
    assertFalse(upperPlayers.get(2).isTurn());
    assertTrue(upperPlayers.get(3).isTurn());

    MvcResult lowerResult = mockMvc.perform(get("/game")
            .param("turnPlayer", "0"))
        .andExpect(status().isOk())
        .andExpect(model().attributeExists("currentTurnPlayer"))
        .andReturn();

    BoardController.Player lowerTurn =
        (BoardController.Player) lowerResult.getModelAndView().getModel().get("currentTurnPlayer");
    assertNotNull(lowerTurn);
    assertEquals(1, lowerTurn.id());
    assertTrue(lowerTurn.isTurn());

    @SuppressWarnings("unchecked")
    List<BoardController.Player> lowerPlayers =
        (List<BoardController.Player>) lowerResult.getModelAndView().getModel().get("players");
    assertTrue(lowerPlayers.get(0).isTurn());
    assertFalse(lowerPlayers.get(1).isTurn());
  }

  @Test
  @DisplayName("差し替えた盤面マスリポジトリの内容が画面モデルにそのまま反映される")
  void testBoardReflectsCustomBoardSquareRepository() {
    List<BoardSquare> customSquares = List.of(
        new BoardSquare(1, 100, 500, "特設スタート", BoardSquare.TYPE_START),
        new BoardSquare(2, 220, 500, "特別交流", BoardSquare.TYPE_EVENT),
        new BoardSquare(3, 340, 500, "早期卒業", BoardSquare.TYPE_GOAL));
    BoardController customController = new BoardController(new BoardSquareRepository(customSquares));

    Model model = new ConcurrentModel();
    String viewName = customController.game(1, 5, 2, 1, 1, model);

    assertEquals("game", viewName);
    assertEquals(customSquares, model.getAttribute("squares"));
    assertEquals("100,500 220,500 340,500", model.getAttribute("trackPoints"));

    @SuppressWarnings("unchecked")
    List<BoardController.Player> players = (List<BoardController.Player>) model.getAttribute("players");
    assertNotNull(players);
    assertEquals(1, players.get(0).currentSquareId());
    assertEquals(3, players.get(1).currentSquareId());
  }

  private static int countMatches(Pattern pattern, String text) {
    Matcher matcher = pattern.matcher(text);
    int count = 0;
    while (matcher.find()) {
      count++;
    }
    return count;
  }
}
