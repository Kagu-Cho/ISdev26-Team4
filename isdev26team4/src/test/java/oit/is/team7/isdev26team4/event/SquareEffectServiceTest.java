package oit.is.team7.isdev26team4.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

import oit.is.team7.isdev26team4.event.MonthlyActionService.MonthlyAction;
import oit.is.team7.isdev26team4.event.SquareEffectService.SquareEffect;
import oit.is.team7.isdev26team4.game.BoardSquare;
import oit.is.team7.isdev26team4.game.BoardSquareRepository;

/** Issue #65 良い・悪いマスの配置と効果。 */
class SquareEffectServiceTest {

  // AC1: 同じ種類の中で良いマスと悪いマスが交互に並び、名前が表示される
  @Test
  void 講義サークルバイトのマスは良いマスと悪いマスが交互に並ぶ() {
    BoardSquareRepository repository = new BoardSquareRepository();
    assertEquals("神講義", repository.findById(3).orElseThrow().name());
    assertEquals("鬼教授の講義", repository.findById(6).orElseThrow().name());
    assertEquals("楽しい合宿", repository.findById(2).orElseThrow().name());
    assertEquals("面倒な飲み会", repository.findById(4).orElseThrow().name());
    assertEquals("ホワイトバイト", repository.findById(7).orElseThrow().name());
    assertEquals("ブラックバイト", repository.findById(11).orElseThrow().name());
    assertEquals(BoardSquare.TYPE_STUDY_BAD, repository.findById(6).orElseThrow().type());
  }

  // AC2・AC3: 鬼教授の講義は、勉強していれば影響なし、していなければ次の半期の合格率-10
  @Test
  void 鬼教授の講義は勉強したかどうかで効果が変わる() {
    assertEquals(0, SquareEffectService.effectOf(BoardSquare.TYPE_STUDY_BAD, MonthlyAction.STUDY).passRateBonus());
    assertEquals(-10,
        SquareEffectService.effectOf(BoardSquare.TYPE_STUDY_BAD, MonthlyAction.PART_TIME).passRateBonus());
  }

  @Test
  void 表の効果どおりに増減する() {
    assertEquals(10, SquareEffectService.effectOf(BoardSquare.TYPE_STUDY_GOOD, MonthlyAction.STUDY).academic());
    assertEquals(3, SquareEffectService.effectOf(BoardSquare.TYPE_STUDY_GOOD, MonthlyAction.CIRCLE).academic());
    assertEquals(10000,
        SquareEffectService.effectOf(BoardSquare.TYPE_WORK_GOOD, MonthlyAction.PART_TIME).money());
    assertEquals(3000, SquareEffectService.effectOf(BoardSquare.TYPE_WORK_GOOD, MonthlyAction.STUDY).money());
    assertEquals(0, SquareEffectService.effectOf(BoardSquare.TYPE_WORK_BAD, MonthlyAction.PART_TIME).academic());
    assertEquals(-5, SquareEffectService.effectOf(BoardSquare.TYPE_WORK_BAD, MonthlyAction.STUDY).academic());
    assertEquals(1, SquareEffectService.effectOf(BoardSquare.TYPE_CLUB_GOOD, MonthlyAction.CIRCLE).connections());
    assertEquals(0, SquareEffectService.effectOf(BoardSquare.TYPE_CLUB_GOOD, MonthlyAction.STUDY).connections());
    assertEquals(0, SquareEffectService.effectOf(BoardSquare.TYPE_CLUB_BAD, MonthlyAction.CIRCLE).money());
    assertEquals(-5000, SquareEffectService.effectOf(BoardSquare.TYPE_CLUB_BAD, MonthlyAction.STUDY).money());
  }

  @Test
  void 良い悪いマス以外は効果なし() {
    SquareEffect none = SquareEffectService.effectOf(BoardSquare.TYPE_EVENT, MonthlyAction.STUDY);
    assertNull(none);
    assertNull(SquareEffectService.effectOf(BoardSquare.TYPE_STUDY, MonthlyAction.STUDY));
  }
}
