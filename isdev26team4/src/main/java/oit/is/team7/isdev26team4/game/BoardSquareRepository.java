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
 * 将来 DB（schema.sql + MyBatis）から読み込む場合も、呼び出し側を変えずにこの内部実装だけを差し替える。
 */
@Repository
public class BoardSquareRepository {

  public static final int DEFAULT_SQUARE_COUNT = 100;

  private final List<BoardSquare> squares;
  private final Map<Integer, BoardSquare> squaresById;
  private final int maxSquareId;

  /**
   * Spring Boot 起動時に利用されるデフォルトコンストラクタ。
   * 標準の100マス盤面を構築して保持する。
   */
  @Autowired
  public BoardSquareRepository() {
    this(createDefaultSquares());
  }

  /**
   * テストなどで任意の盤面マス定義へ差し替えるためのコンストラクタ。
   */
  public BoardSquareRepository(List<BoardSquare> squares) {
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

  /**
   * 標準100マスのすごろく盤面データを作成する。
   * 下段（1年生・入学）から上段（4年生・卒業）に向かって登るS字蛇行コース（全100マス）。
   */
  public static List<BoardSquare> createDefaultSquares() {
    List<BoardSquare> defaultSquares = new ArrayList<>(DEFAULT_SQUARE_COUNT);
    // 講義・サークル・バイトは、同じ種類の中で良いマスと悪いマスを交互に並べる（最初は良いマス）
    int studyCount = 0;
    int clubCount = 0;
    int workCount = 0;

    for (int i = 1; i <= DEFAULT_SQUARE_COUNT; i++) {
      int row = (i - 1) / 10; // 0〜9段
      int col = (i - 1) % 10; // 0〜9列

      // S字コースにするため、偶数段は左→右、奇数段は右→左の向きで X 座標を決める
      int x;
      if (row % 2 == 0) {
        x = 75 + col * 115;
      } else {
        x = 75 + (9 - col) * 115;
      }
      // 下段（780px）から上段（78px）に向かって進むように Y 座標を決める
      int y = 780 - (row * 78);

      String type;
      String name;
      if (i == 1) {
        type = BoardSquare.TYPE_START;
        name = "入学";
      } else if (i == DEFAULT_SQUARE_COUNT) {
        type = BoardSquare.TYPE_GOAL;
        name = "卒業";
      } else if (i % 25 == 0) {
        // 25, 50, 75 マスは進級試験マス（50マス目は10の倍数でもあるが試験を優先する）
        type = BoardSquare.TYPE_EXAM;
        name = "進級試験";
      } else if (i % 10 == 0) {
        // 50, 100 を除く 10 の倍数（10, 20, 30, 40, 60, 70, 80, 90）は交流マス
        type = BoardSquare.TYPE_EVENT;
        name = "大学祭";
      } else if (i % 10 == 5 || i % 10 == 8) {
        // 各10マスの5と8はハプニングマス（25, 75 は上で進級試験になる）
        type = BoardSquare.TYPE_HAPPENING;
        name = "ハプニング";
      } else if (i % 3 == 0) {
        boolean good = studyCount++ % 2 == 0;
        type = good ? BoardSquare.TYPE_STUDY_GOOD : BoardSquare.TYPE_STUDY_BAD;
        name = good ? "神講義" : "鬼教授の講義";
      } else if (i % 2 == 0) {
        boolean good = clubCount++ % 2 == 0;
        type = good ? BoardSquare.TYPE_CLUB_GOOD : BoardSquare.TYPE_CLUB_BAD;
        name = good ? "楽しい合宿" : "面倒な飲み会";
      } else {
        boolean good = workCount++ % 2 == 0;
        type = good ? BoardSquare.TYPE_WORK_GOOD : BoardSquare.TYPE_WORK_BAD;
        name = good ? "ホワイトバイト" : "ブラックバイト";
      }

      defaultSquares.add(new BoardSquare(i, x, y, name, type));
    }
    return defaultSquares;
  }
}
