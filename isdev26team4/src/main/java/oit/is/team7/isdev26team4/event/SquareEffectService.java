package oit.is.team7.isdev26team4.event;

import oit.is.team7.isdev26team4.event.MonthlyActionService.MonthlyAction;
import oit.is.team7.isdev26team4.game.BoardSquare;

/**
 * 良い・悪いマスの効果（Issue #65）。止まったマスの種類と、その月に選んだ行動で効果が決まる。
 * 範囲チェック（学力0〜100、所持金0円以上）は TurnService が行う。
 */
public final class SquareEffectService {

  /** 効果1回分。passRateBonus は次の半期の合格率の補正（ポイント）。message は手番メッセージ用。 */
  public record SquareEffect(int academic, int money, int connections, int passRateBonus, String message) {
  }

  private SquareEffectService() {
  }

  /** 良い・悪いマスでなければ null を返す。 */
  public static SquareEffect effectOf(String squareType, MonthlyAction action) {
    boolean studied = action == MonthlyAction.STUDY;
    boolean worked = action == MonthlyAction.PART_TIME;
    boolean joinedCircle = action == MonthlyAction.CIRCLE;
    return switch (squareType) {
      case BoardSquare.TYPE_STUDY_GOOD -> studied
          ? new SquareEffect(10, 0, 0, 0, "神講義: 学力+10")
          : new SquareEffect(3, 0, 0, 0, "神講義: 学力+3");
      case BoardSquare.TYPE_STUDY_BAD -> studied
          ? new SquareEffect(0, 0, 0, 0, "鬼教授の講義: 予習していたので影響なし")
          : new SquareEffect(0, 0, 0, -10, "鬼教授の講義: 抜き打ち小テストで次の半期の合格率-10");
      case BoardSquare.TYPE_WORK_GOOD -> worked
          ? new SquareEffect(0, 10000, 0, 0, "ホワイトバイト: 所持金+10,000円")
          : new SquareEffect(0, 3000, 0, 0, "ホワイトバイト: 所持金+3,000円");
      case BoardSquare.TYPE_WORK_BAD -> worked
          ? new SquareEffect(0, 0, 0, 0, "ブラックバイト: 影響なし")
          : new SquareEffect(-5, 0, 0, 0, "ブラックバイト: 急な呼び出しで学力-5");
      case BoardSquare.TYPE_CLUB_GOOD -> joinedCircle
          ? new SquareEffect(0, 0, 1, 0, "楽しい合宿: 人脈+1")
          : new SquareEffect(0, 0, 0, 0, "楽しい合宿: 影響なし");
      case BoardSquare.TYPE_CLUB_BAD -> joinedCircle
          ? new SquareEffect(0, 0, 0, 0, "面倒な飲み会: 影響なし")
          : new SquareEffect(0, -5000, 0, 0, "面倒な飲み会: 断りきれずに所持金-5,000円");
      default -> null;
    };
  }
}
