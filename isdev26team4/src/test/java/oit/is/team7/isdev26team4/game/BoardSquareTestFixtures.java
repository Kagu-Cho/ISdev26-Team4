package oit.is.team7.isdev26team4.game;

import java.util.ArrayList;
import java.util.List;

final class BoardSquareTestFixtures {

  private BoardSquareTestFixtures() {
  }

  static List<BoardSquare> defaultSquares() {
    List<BoardSquare> squares = new ArrayList<>(BoardSquareRepository.DEFAULT_SQUARE_COUNT);
    for (int id = 1; id <= BoardSquareRepository.DEFAULT_SQUARE_COUNT; id++) {
      int row = (id - 1) / 10;
      int col = (id - 1) % 10;
      int x = 75 + (row % 2 == 0 ? col : 9 - col) * 115;
      int y = 780 - row * 78;

      String type;
      String name;
      if (id == 1) {
        type = BoardSquare.TYPE_START;
        name = "入学";
      } else if (id == BoardSquareRepository.DEFAULT_SQUARE_COUNT) {
        type = BoardSquare.TYPE_GOAL;
        name = "卒業";
      } else if (id % 25 == 0) {
        type = BoardSquare.TYPE_EXAM;
        name = "進級試験";
      } else if (id % 10 == 0) {
        type = BoardSquare.TYPE_EVENT;
        name = "大学祭";
      } else if (id % 3 == 0) {
        type = BoardSquare.TYPE_STUDY;
        name = "講義";
      } else if (id % 2 == 0) {
        type = BoardSquare.TYPE_CLUB;
        name = "サークル";
      } else {
        type = BoardSquare.TYPE_WORK;
        name = "バイト";
      }
      squares.add(new BoardSquare(id, x, y, name, type));
    }
    return List.copyOf(squares);
  }
}
