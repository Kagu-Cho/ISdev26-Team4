package oit.is.team7.isdev26team4.game;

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
 * DB（schema.sql）から MyBatis Mapper 経由でマスタを読み込み、呼び出し側へ提供する。
 */
@Repository
public class BoardSquareRepository {

  public static final int DEFAULT_SQUARE_COUNT = 100;

  private final BoardSquareMapper mapper;
  private final List<BoardSquare> squares;
  private final Map<Integer, BoardSquare> squaresById;
  private final int maxSquareId;

  /**
   * Spring Boot 起動時に利用されるコンストラクタ。標準盤面をDBから読み込む。
   */
  @Autowired
  public BoardSquareRepository(BoardSquareMapper mapper) {
    if (mapper == null) {
      throw new IllegalArgumentException("盤面マッパーは必須です");
    }
    this.mapper = mapper;
    this.squares = List.of();
    this.squaresById = Map.of();
    this.maxSquareId = 0;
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

    this.mapper = null;
    this.squares = List.copyOf(squares);
    this.squaresById = Collections.unmodifiableMap(indexMap);
    this.maxSquareId = squares.size();
  }

  /** 盤面の全マスを定義順（読み取り専用リスト）で返す。 */
  public List<BoardSquare> findAll() {
    return mapper == null ? squares : validateMapperSquares(mapper.findAll());
  }

  /** 指定したマスIDに対応するマス情報を返す。存在しない場合は空を返す。 */
  public Optional<BoardSquare> findById(int squareId) {
    if (mapper == null) {
      return Optional.ofNullable(squaresById.get(squareId));
    }
    return findAll().stream().filter(square -> square.id() == squareId).findFirst();
  }

  /** 盤面内の最大マスID（標準盤面では100）を返す。 */
  public int getMaxSquareId() {
    return mapper == null ? maxSquareId : findAll().size();
  }

  private static List<BoardSquare> validateMapperSquares(List<BoardSquare> rows) {
    return new BoardSquareRepository(rows).squares;
  }
}
