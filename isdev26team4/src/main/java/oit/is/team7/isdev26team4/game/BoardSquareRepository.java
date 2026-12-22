package oit.is.team7.isdev26team4.game;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Repository;

/**
 * 盤面のマス定義（1〜100マス）を一元管理して提供する窓口クラス。
 * 画面表示（BoardController）と移動判定（MovementService）の両方がこのクラスを参照する。
 * マスの座標と盤面の大きさは {@link BoardLayout}（board/board-layout.json）から読み、
 * マスの名前と種類はこのクラスの {@link #createDefaultSquares(BoardLayout)} で決める。
 */
@Repository
public class BoardSquareRepository {

  public static final int DEFAULT_SQUARE_COUNT = 100;

  private final List<BoardSquare> squares;
  private final Map<Integer, BoardSquare> squaresById;
  private final int maxSquareId;
  private final BoardLayout layout;

  /**
   * Spring Boot 起動時に利用されるデフォルトコンストラクタ。
   * 標準の配置ファイルを読み、標準の100マス盤面を構築して保持する。
   */
  @Autowired
  public BoardSquareRepository() {
    this(createDefaultSquares(DefaultLayout.LAYOUT), DefaultLayout.LAYOUT);
  }

  /** 標準の配置ファイルは、最初に使うときに1回だけ読む。 */
  private static final class DefaultLayout {
    static final BoardLayout LAYOUT = BoardLayout.loadDefault();
  }

  /**
   * テストなどで任意の盤面マス定義へ差し替えるためのコンストラクタ。
   * 盤面の大きさは、すべてのマスが収まるように座標から決める。
   */
  public BoardSquareRepository(List<BoardSquare> squares) {
    this(squares, squares == null || squares.isEmpty() ? null : BoardLayout.fitting(squares));
  }

  private BoardSquareRepository(List<BoardSquare> squares, BoardLayout layout) {
    if (squares == null || squares.isEmpty()) {
      throw new IllegalArgumentException("盤面マスデータは1件以上指定してください");
    }

    // 移動計算（現在ID + 出目）や画面表示のクランプ（1〜最大ID）が欠番なしで動くよう、
    // マスIDが 1 から順番に連番（1, 2, ..., squares.size()）になっていることを入口で検証する
    Map<Integer, BoardSquare> indexMap = new LinkedHashMap<>();
    for (int index = 0; index < squares.size(); index++) {
      BoardSquare square = squares.get(index);
      if (square == null) {
        throw new IllegalArgumentException("盤面マスデータにnullを含めることはできません");
      }
      if (indexMap.containsKey(square.id())) {
        throw new IllegalArgumentException("マスIDが重複しています: " + square.id());
      }
      int expectedId = index + 1;
      if (square.id() != expectedId) {
        throw new IllegalArgumentException(
            "盤面マスIDは1から連番で指定してください（期待: " + expectedId + ", 実際: " + square.id() + "）");
      }
      indexMap.put(square.id(), square);
    }

    this.squares = List.copyOf(squares);
    this.squaresById = Collections.unmodifiableMap(indexMap);
    this.maxSquareId = squares.size();
    this.layout = layout;
  }

  /** 盤面の全マスを定義順（読み取り専用リスト）で返す。 */
  public List<BoardSquare> findAll() {
    return squares;
  }

  /** 指定したマスIDに対応するマス情報を返す。存在しない場合は空を返す。 */
  public Optional<BoardSquare> findById(int squareId) {
    return Optional.ofNullable(squaresById.get(squareId));
  }

  /** 盤面内の最大マスID（標準盤面では100）を返す。 */
  public int getMaxSquareId() {
    return maxSquareId;
  }

  /** 盤面の大きさ・飾り・区画などの配置データを返す。 */
  public BoardLayout getLayout() {
    return layout;
  }

  /** 標準の配置ファイルの座標で、標準100マスのすごろく盤面データを作成する。 */
  public static List<BoardSquare> createDefaultSquares() {
    return createDefaultSquares(DefaultLayout.LAYOUT);
  }

  /**
   * 指定した配置データの座標で、標準100マスのすごろく盤面データを作成する。
   * 座標は配置データから取り、マスの名前と種類はマス番号から決める。
   */
  public static List<BoardSquare> createDefaultSquares(BoardLayout layout) {
    if (layout.squares().size() != DEFAULT_SQUARE_COUNT) {
      throw new IllegalArgumentException(
          "標準盤面の配置データは" + DEFAULT_SQUARE_COUNT + "マス必要です（実際: " + layout.squares().size() + "）");
    }
    Map<Integer, BoardLayout.SquarePosition> positions = layout.positionsById();
    List<BoardSquare> defaultSquares = new ArrayList<>(DEFAULT_SQUARE_COUNT);

    for (int i = 1; i <= DEFAULT_SQUARE_COUNT; i++) {
      BoardLayout.SquarePosition position = positions.get(i);
      int x = position.x();
      int y = position.y();

      String type;
      String name;
      if (i == 1) {
        type = BoardSquare.TYPE_START;
        name = "入学";
      } else if (i == DEFAULT_SQUARE_COUNT) {
        // 卒業の判定は半期判定で行うため、表示名は「卒業判定」とする（中央の「卒業」は飾り）
        type = BoardSquare.TYPE_GOAL;
        name = "卒業判定";
      } else if (i % 25 == 0) {
        // 25, 50, 75 マスは進級試験マス（50マス目は10の倍数でもあるが試験を優先する）
        type = BoardSquare.TYPE_EXAM;
        name = "進級試験";
      } else if (i % 10 == 0) {
        // 50, 100 を除く 10 の倍数（10, 20, 30, 40, 60, 70, 80, 90）は交流マス
        type = BoardSquare.TYPE_EVENT;
        name = "大学祭";
      } else if (i % 3 == 0) {
        type = BoardSquare.TYPE_STUDY;
        name = "講義";
      } else if (i % 2 == 0) {
        type = BoardSquare.TYPE_CLUB;
        name = "サークル";
      } else {
        type = BoardSquare.TYPE_WORK;
        name = "バイト";
      }

      defaultSquares.add(new BoardSquare(i, x, y, name, type));
    }
    return defaultSquares;
  }
}
