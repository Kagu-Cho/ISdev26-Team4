package oit.is.team7.isdev26team4.game;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 盤面の配置ファイル（board/board-layout.json）の読み込みと検証のテスト（Issue #67）。 */
class BoardLayoutTest {

  private static InputStream json(String text) {
    return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
  }

  private static String layoutWith(String squares) {
    return """
        {"width": 1000, "height": 800, "landmarks": [], "areas": [], "squares": [%s]}
        """.formatted(squares);
  }

  @Test
  @DisplayName("#67 AC1: 付属の配置ファイルは100マスで、1〜100の連番がすべて盤面の内側にある")
  void defaultLayoutHas100SquaresInsideTheBoard() {
    BoardLayout layout = BoardLayout.loadDefault();

    assertEquals(2600, layout.width());
    assertEquals(1800, layout.height());
    assertEquals(100, layout.squares().size());
    for (int i = 0; i < layout.squares().size(); i++) {
      BoardLayout.SquarePosition square = layout.squares().get(i);
      assertEquals(i + 1, square.id());
      assertTrue(square.x() > 0 && square.x() < layout.width(), "x of square " + square.id());
      assertTrue(square.y() > 0 && square.y() < layout.height(), "y of square " + square.id());
    }
    assertEquals(1, layout.landmarks().size());
    assertEquals(100, layout.landmarks().get(0).linkFrom());
    assertEquals(4, layout.areas().size());
  }

  @Test
  @DisplayName("#67 AC1: 標準盤面の座標は配置ファイルの値になり、名前と種類は今までどおりマス番号で決まる")
  void defaultSquaresTakeCoordinatesFromLayout() {
    BoardLayout layout = BoardLayout.loadDefault();
    List<BoardSquare> squares = BoardSquareRepository.createDefaultSquares(layout);

    assertEquals(layout.squares().get(0).x(), squares.get(0).x());
    assertEquals(layout.squares().get(0).y(), squares.get(0).y());
    assertEquals(BoardSquare.TYPE_START, squares.get(0).type());
    assertEquals(BoardSquare.TYPE_EVENT, squares.get(9).type());
    assertEquals(BoardSquare.TYPE_EXAM, squares.get(24).type());
    assertEquals(BoardSquare.TYPE_GOAL, squares.get(99).type());
    assertEquals("卒業判定", squares.get(99).name());
  }

  @Test
  @DisplayName("#67 AC2: マス番号が重複していると、その番号を示して読み込みを止める")
  void duplicateSquareIdIsRejected() {
    IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> BoardLayout.load(json(
        layoutWith("{\"id\": 1, \"x\": 10, \"y\": 10}, {\"id\": 2, \"x\": 20, \"y\": 20}, {\"id\": 2, \"x\": 30, \"y\": 30}"))));
    assertTrue(ex.getMessage().contains("重複") && ex.getMessage().contains("2"), ex.getMessage());
  }

  @Test
  @DisplayName("#67 AC2: マス番号が抜けていると、抜けた番号を示して読み込みを止める")
  void missingSquareIdIsRejected() {
    IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> BoardLayout.load(json(
        layoutWith("{\"id\": 1, \"x\": 10, \"y\": 10}, {\"id\": 2, \"x\": 20, \"y\": 20}, {\"id\": 4, \"x\": 30, \"y\": 30}"))));
    assertTrue(ex.getMessage().contains("抜けて") && ex.getMessage().contains("3"), ex.getMessage());
  }

  @Test
  @DisplayName("#67 AC2: 盤面の外にあるマスは、その番号を示して読み込みを止める")
  void squareOutsideTheBoardIsRejected() {
    IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> BoardLayout.load(json(
        layoutWith("{\"id\": 1, \"x\": 10, \"y\": 10}, {\"id\": 2, \"x\": 1200, \"y\": 20}"))));
    assertTrue(ex.getMessage().contains("マス2"), ex.getMessage());
  }

  @Test
  @DisplayName("#67 AC2: JSON の形式が壊れていると読み込みを止める")
  void malformedJsonIsRejected() {
    assertThrows(IllegalArgumentException.class, () -> BoardLayout.load(json("{\"width\": 1000, \"squares\": [")));
  }

  @Test
  @DisplayName("#67: 標準盤面に100マス以外の配置ファイルを渡すと止める")
  void defaultSquaresRequire100Positions() {
    BoardLayout small = BoardLayout.load(json(layoutWith("{\"id\": 1, \"x\": 10, \"y\": 10}")));
    assertThrows(IllegalArgumentException.class, () -> BoardSquareRepository.createDefaultSquares(small));
  }
}
