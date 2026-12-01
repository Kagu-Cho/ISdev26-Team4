package oit.is.team7.isdev26team4.game;

import java.util.List;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
public class BoardController {

  private static final int MIN_SQUARE_ID = 1;
  private static final int MIN_PLAYER_ID = 1;
  private static final int MAX_PLAYER_ID = 4;

  public record Player(int id, String name, int currentSquareId, String color, boolean isTurn) {}

  private final BoardSquareRepository boardSquareRepository;

  @Autowired
  public BoardController(BoardSquareRepository boardSquareRepository) {
    if (boardSquareRepository == null) {
      throw new IllegalArgumentException("盤面マスリポジトリは必須です");
    }
    this.boardSquareRepository = boardSquareRepository;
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
        new Player(1, "プレイヤー1", clamp(p1Pos, MIN_SQUARE_ID, maxSquareId), "#e53e3e", activeTurn == 1),
        new Player(2, "プレイヤー2", clamp(p2Pos, MIN_SQUARE_ID, maxSquareId), "#3182ce", activeTurn == 2),
        new Player(3, "プレイヤー3", clamp(p3Pos, MIN_SQUARE_ID, maxSquareId), "#38a169", activeTurn == 3),
        new Player(4, "プレイヤー4", clamp(p4Pos, MIN_SQUARE_ID, maxSquareId), "#d69e2e", activeTurn == 4)
    );

    Player currentTurn = players.get(activeTurn - 1);

    // マス間を線で結ぶためのSVG用ポリライン座標文字列 ("x1,y1 x2,y2 ...")
    String trackPoints = squares.stream()
        .map(s -> s.x() + "," + s.y())
        .collect(Collectors.joining(" "));

    model.addAttribute("squares", squares);
    model.addAttribute("trackPoints", trackPoints);
    model.addAttribute("players", players);
    model.addAttribute("currentTurnPlayer", currentTurn);

    return "game";
  }

  private static int clamp(int value, int min, int max) {
    return Math.max(min, Math.min(max, value));
  }
}
