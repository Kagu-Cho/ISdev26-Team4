package oit.is.team7.isdev26team4.game;

/**
 * 盤面の1マス分のマスタ情報を表すレコード。
 * 画面表示（座標・マス名・見た目用種別）と移動判定（イベント・ゴール判定）の両方で共通利用する。
 */
public record BoardSquare(int id, int x, int y, String name, String type) {

  public static final String TYPE_START = "START";
  public static final String TYPE_GOAL = "GOAL";
  public static final String TYPE_EXAM = "EXAM";
  public static final String TYPE_EVENT = "EVENT";
  public static final String TYPE_STUDY = "STUDY";
  public static final String TYPE_CLUB = "CLUB";
  public static final String TYPE_WORK = "WORK";
  public static final String TYPE_HAPPENING = "HAPPENING";
  // 良い・悪いマス（Issue #65）。止まった月の行動で効果が変わる
  public static final String TYPE_STUDY_GOOD = "STUDY_GOOD";
  public static final String TYPE_STUDY_BAD = "STUDY_BAD";
  public static final String TYPE_CLUB_GOOD = "CLUB_GOOD";
  public static final String TYPE_CLUB_BAD = "CLUB_BAD";
  public static final String TYPE_WORK_GOOD = "WORK_GOOD";
  public static final String TYPE_WORK_BAD = "WORK_BAD";

  public BoardSquare {
    if (id < 1) {
      throw new IllegalArgumentException("マスIDは1以上で指定してください");
    }
    if (name == null || name.isBlank()) {
      throw new IllegalArgumentException("マス名は必須です");
    }
    if (type == null || type.isBlank()) {
      throw new IllegalArgumentException("マス種別は必須です");
    }
  }

  /** このマスがゴール（卒業判定地点）かどうかを返す。 */
  public boolean isGoal() {
    return TYPE_GOAL.equals(type);
  }

  /** このマスが交流イベントを発生させるマスかどうかを返す。 */
  public boolean isEvent() {
    return TYPE_EVENT.equals(type);
  }

  /** このマスがハプニング（出来事カードを引く）マスかどうかを返す。 */
  public boolean isHappening() {
    return TYPE_HAPPENING.equals(type);
  }
}
