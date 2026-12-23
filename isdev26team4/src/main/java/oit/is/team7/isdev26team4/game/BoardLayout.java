package oit.is.team7.isdev26team4.game;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * 盤面の見た目のための配置データ（Issue #67）。
 * {@code board/board-layout.json} から、盤面の大きさ、各マスの座標、中央の飾り、学年の区画を読む。
 * マスの名前と種類はここでは持たず、{@link BoardSquareRepository} が決める。
 */
public record BoardLayout(
    int width,
    int height,
    List<Landmark> landmarks,
    List<Area> areas,
    List<SquarePosition> squares) {

  /** クラスパス上の標準の配置ファイル。 */
  public static final String DEFAULT_RESOURCE = "board/board-layout.json";

  /** 差し替え盤面（テストなど）でマスの外側に空ける余白。 */
  private static final int FIT_MARGIN = 80;

  /** マスの中心座標。 */
  public record SquarePosition(int id, int x, int y) {}

  /** 盤面上の飾り（マスではない）。linkFrom は道でつなぐマスのID（つながない場合は0）。 */
  public record Landmark(String kind, String label, int x, int y, int width, int height, int linkFrom) {}

  /** 学年の区画。from〜to はその区画に入るマスIDの範囲。 */
  public record Area(String name, int from, int to, int x, int y, int width, int height, int labelX, int labelY) {}

  public BoardLayout {
    if (width <= 0 || height <= 0) {
      throw new IllegalArgumentException("盤面の大きさは1以上で指定してください（width=" + width + ", height=" + height + "）");
    }
    if (squares == null || squares.isEmpty()) {
      throw new IllegalArgumentException("盤面の配置データにマスがありません");
    }
    validateSquares(squares, width, height);
    landmarks = landmarks == null ? List.of() : List.copyOf(landmarks);
    areas = areas == null ? List.of() : List.copyOf(areas);
    squares = List.copyOf(squares);
  }

  /** 標準の配置ファイルを読み込む。 */
  public static BoardLayout loadDefault() {
    try (InputStream in = BoardLayout.class.getClassLoader().getResourceAsStream(DEFAULT_RESOURCE)) {
      if (in == null) {
        throw new IllegalStateException("盤面の配置ファイルが見つかりません: " + DEFAULT_RESOURCE);
      }
      return load(in);
    } catch (IOException ex) {
      throw new UncheckedIOException("盤面の配置ファイルを読み込めません: " + DEFAULT_RESOURCE, ex);
    }
  }

  /** JSON から配置データを読み込む。形式が誤っている場合は IllegalArgumentException を投げる。 */
  public static BoardLayout load(InputStream json) {
    try {
      return JsonMapper.builder().build().readValue(json, BoardLayout.class);
    } catch (JacksonException ex) {
      // record の検証で投げた例外は、そのメッセージのまま呼び出し側へ返す
      Throwable cause = ex.getCause();
      if (cause instanceof IllegalArgumentException illegal) {
        throw illegal;
      }
      throw new IllegalArgumentException("盤面の配置ファイルの形式が正しくありません: " + ex.getOriginalMessage(), ex);
    }
  }

  /**
   * 座標を持つマス一覧から、すべてのマスが収まる配置データを作る（飾りと区画はなし）。
   * テストなどで任意のマス定義へ差し替えたときに、盤面の大きさを決めるために使う。
   */
  public static BoardLayout fitting(List<BoardSquare> boardSquares) {
    int maxX = 0;
    int maxY = 0;
    List<SquarePosition> positions = new ArrayList<>(boardSquares.size());
    for (BoardSquare square : boardSquares) {
      maxX = Math.max(maxX, square.x());
      maxY = Math.max(maxY, square.y());
      positions.add(new SquarePosition(square.id(), square.x(), square.y()));
    }
    return new BoardLayout(maxX + FIT_MARGIN, maxY + FIT_MARGIN, List.of(), List.of(), positions);
  }

  /** マスIDから座標を引く表を返す。 */
  public Map<Integer, SquarePosition> positionsById() {
    Map<Integer, SquarePosition> map = new LinkedHashMap<>();
    for (SquarePosition position : squares) {
      map.put(position.id(), position);
    }
    return map;
  }

  private static void validateSquares(List<SquarePosition> squares, int width, int height) {
    Set<Integer> seen = new HashSet<>();
    for (SquarePosition square : squares) {
      if (square == null) {
        throw new IllegalArgumentException("盤面の配置データに空のマスがあります");
      }
      if (!seen.add(square.id())) {
        throw new IllegalArgumentException("盤面の配置データでマスIDが重複しています: " + square.id());
      }
      if (square.x() < 0 || square.x() > width || square.y() < 0 || square.y() > height) {
        throw new IllegalArgumentException("マス" + square.id() + "の座標が盤面の外です（x=" + square.x() + ", y=" + square.y() + "）");
      }
    }
    for (int id = 1; id <= squares.size(); id++) {
      if (!seen.contains(id)) {
        throw new IllegalArgumentException("盤面の配置データでマスIDが抜けています: " + id);
      }
    }
  }
}
