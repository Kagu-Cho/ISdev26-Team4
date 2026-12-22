package oit.is.team7.isdev26team4.exam;

import static oit.is.team7.isdev26team4.exam.SemesterExamService.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.random.RandomGenerator;

import org.junit.jupiter.api.Test;

import oit.is.team7.isdev26team4.exam.SemesterExamService.CourseResult;
import oit.is.team7.isdev26team4.exam.SemesterExamService.SemesterResult;

class SemesterExamServiceTest {

  /** 指定した順に nextDouble を返す乱数。足りなくなったら失敗させる。 */
  private static final class FixedRandom implements RandomGenerator {
    private final Deque<Double> values = new ArrayDeque<>();

    FixedRandom(double... values) {
      Arrays.stream(values).forEach(this.values::add);
    }

    @Override
    public double nextDouble() {
      if (values.isEmpty()) {
        throw new IllegalStateException("用意した乱数を使い切りました");
      }
      return values.poll();
    }

    @Override
    public long nextLong() {
      throw new UnsupportedOperationException();
    }

    int remaining() {
      return values.size();
    }
  }

  /** 過去問判定8回分と合否判定8回分を連結する。 */
  private static double[] draws(double[] pastExamDraws, double[] passDraws) {
    double[] all = new double[16];
    System.arraycopy(pastExamDraws, 0, all, 0, 8);
    System.arraycopy(passDraws, 0, all, 8, 8);
    return all;
  }

  private static double[] repeat(double value) {
    double[] a = new double[8];
    Arrays.fill(a, value);
    return a;
  }

  // 学力20なら合格率は 40% + 20 × 0.5% = 50%（過去問ありで70%）。合否の境界を確かめるテストで使う
  private static final int ACADEMIC_FOR_50_PERCENT = 20;

  private final SemesterExamService service = new SemesterExamService();

  // #62 AC1
  @Test
  void 学力100で過去問なしなら合格率は90パーセント() {
    assertEquals(0.90, service.passRate(100, false), 1e-9);
  }

  // #62 AC2
  @Test
  void 学力0で過去問なしなら合格率は40パーセント() {
    assertEquals(0.40, service.passRate(0, false), 1e-9);
  }

  // #62 AC3
  @Test
  void 学力50で過去問ありなら合格率は85パーセント() {
    assertEquals(0.85, service.passRate(50, true), 1e-9);
  }

  // #62 AC4
  @Test
  void 過去問込みの合格率は95パーセントで頭打ちになる() {
    assertEquals(0.95, service.passRate(100, true), 1e-9);
    assertEquals(0.95, service.passRate(80, true), 1e-9);
  }

  // #62 AC1: 半期判定でも学力の合格率が使われる（学力100は乱数0.89で合格、0.9で不合格）
  @Test
  void 半期判定では学力に応じた合格率で合否を決める() {
    double[] pass = { 0.89, 0.9, 0.89, 0.9, 0.89, 0.9, 0.89, 0.9 };
    SemesterResult result = new SemesterExamService(new FixedRandom(draws(repeat(0.0), pass)))
        .settle(0, 100, 0);
    assertEquals(4 * CREDITS_PER_COURSE, result.earnedCredits());
  }

  // #63: 集中講義で科目数が増えると、その数だけ判定する
  @Test
  void 科目数を10にすると10科目判定して最大20単位を得る() {
    // 乱数はすべて0.0（過去問10回 + 合否10回）なので全科目合格
    SemesterResult result = new SemesterExamService(new FixedRandom(new double[20])).settle(0, 50, 0, 10);
    assertEquals(10, result.courses().size());
    assertEquals(20, result.earnedCredits());
    assertEquals(10, result.courses().get(9).courseNumber());
  }

  // #64: ハプニングによる次の半期の補正
  @Test
  void 合格率の補正は加算され0から95パーセントに収まる() {
    assertEquals(0.40, service.passRate(ACADEMIC_FOR_50_PERCENT, false, -10), 1e-9);
    assertEquals(0.60, service.passRate(ACADEMIC_FOR_50_PERCENT, false, 10), 1e-9);
    assertEquals(0.0, service.passRate(0, false, -50), 1e-9);
    assertEquals(0.95, service.passRate(100, true, 10), 1e-9);
  }

  @Test
  void 過去問確定の科目は人脈0でも過去問ありになる() {
    // 人脈0なので通常は過去問なし。先頭1科目だけ過去問ありになり、合格率70%（乱数0.6で合格）
    SemesterResult result = new SemesterExamService(new FixedRandom(draws(repeat(0.0), repeat(0.6))))
        .settle(0, ACADEMIC_FOR_50_PERCENT, 0, 8, 0, 1, 0);
    assertTrue(result.courses().get(0).pastExamObtained());
    assertTrue(result.courses().get(0).passed());
    assertTrue(result.courses().subList(1, 8).stream().noneMatch(CourseResult::passed));
  }

  @Test
  void 落単は合格した科目を後ろから1科目不合格にする() {
    SemesterResult result = new SemesterExamService(new FixedRandom(draws(repeat(0.0), repeat(0.0))))
        .settle(0, ACADEMIC_FOR_50_PERCENT, 0, 8, 0, 0, 1);
    assertEquals(14, result.earnedCredits());
    assertTrue(!result.courses().get(7).passed());
    assertTrue(result.courses().get(6).passed());
  }

  @Test
  void 科目数が8未満や10より多いと例外になる() {
    assertThrows(IllegalArgumentException.class, () -> service.settle(0, 50, 0, 7));
    assertThrows(IllegalArgumentException.class, () -> service.settle(0, 50, 0, 11));
  }

  @Test
  void 学力が範囲外なら例外になる() {
    assertThrows(IllegalArgumentException.class, () -> service.passRate(-1, false));
    assertThrows(IllegalArgumentException.class, () -> service.passRate(101, false));
    assertThrows(IllegalArgumentException.class, () -> service.settle(0, 101, 0));
  }

  // AC1
  @Test
  void 過去問入手率は人脈1につき10パーセント() {
    assertEquals(0.0, service.pastExamRate(0), 1e-9);
    assertEquals(0.3, service.pastExamRate(3), 1e-9);
    assertEquals(0.9, service.pastExamRate(9), 1e-9);
  }

  // AC1 境界値
  @Test
  void 過去問入手率は100パーセントで頭打ちになる() {
    assertEquals(1.0, service.pastExamRate(10), 1e-9);
    assertEquals(1.0, service.pastExamRate(25), 1e-9);
    assertEquals(1.0, service.pastExamRate(Integer.MAX_VALUE), 1e-9);
  }

  // AC1 失敗例
  @Test
  void 人脈が負なら例外になる() {
    assertThrows(IllegalArgumentException.class, () -> service.pastExamRate(-1));
  }

  // AC2
  @Test
  void 過去問を入手した科目の合格率は未入手より20ポイント高い() {
    assertEquals(0.5, service.passRate(ACADEMIC_FOR_50_PERCENT, false), 1e-9);
    assertEquals(0.7, service.passRate(ACADEMIC_FOR_50_PERCENT, true), 1e-9);
  }

  // AC2・AC4: 同じ乱数0.6で、過去問ありは合格・なしは不合格
  @Test
  void 同じ乱数でも過去問を入手した科目だけが合格する() {
    // 人脈5（入手率50%）: 科目1〜4は過去問入手、5〜8は未入手
    double[] exam = { 0.1, 0.2, 0.3, 0.4, 0.5, 0.6, 0.7, 0.8 };
    FixedRandom random = new FixedRandom(draws(exam, repeat(0.6)));
    SemesterResult result = new SemesterExamService(random).settle(5, ACADEMIC_FOR_50_PERCENT, 0);

    for (CourseResult c : result.courses()) {
      boolean expected = c.courseNumber() <= 4;
      assertEquals(expected, c.pastExamObtained(), "過去問 科目" + c.courseNumber());
      assertEquals(expected, c.passed(), "合否 科目" + c.courseNumber());
    }
    assertEquals(8, result.earnedCredits());
    assertEquals(0, random.remaining());
  }

  // AC3
  @Test
  void 合格1科目につき2単位を判定前の単位に加算する() {
    // 過去問なし（人脈0）。合格率50%: 0.49は合格、0.5は不合格
    double[] pass = { 0.49, 0.5, 0.0, 0.99, 0.49, 0.5, 0.49, 0.5 };
    SemesterResult result = new SemesterExamService(new FixedRandom(draws(repeat(0.0), pass)))
        .settle(0, ACADEMIC_FOR_50_PERCENT, 30);

    assertEquals(8, result.courses().size());
    assertEquals(4 * CREDITS_PER_COURSE, result.earnedCredits());
    assertEquals(30 + 8, result.totalCredits());
  }

  // AC3 境界値: 全科目合格で最大16単位
  @Test
  void 全科目合格なら1半期16単位を得る() {
    SemesterResult result = new SemesterExamService(new FixedRandom(draws(repeat(0.0), repeat(0.0))))
        .settle(10, ACADEMIC_FOR_50_PERCENT, 108);
    assertEquals(16, result.earnedCredits());
    assertEquals(124, result.totalCredits());
  }

  // AC3 失敗例: 全科目不合格なら単位は増えない
  @Test
  void 全科目不合格なら単位は増えない() {
    SemesterResult result = new SemesterExamService(
        new FixedRandom(draws(repeat(0.99), repeat(0.99)))).settle(3, ACADEMIC_FOR_50_PERCENT, 20);
    assertEquals(0, result.earnedCredits());
    assertEquals(20, result.totalCredits());
    assertTrue(result.courses().stream().noneMatch(CourseResult::passed));
  }

  // AC4 境界値: 入手率0%は乱数0.0でも入手できない
  @Test
  void 人脈0なら乱数が0でも過去問を入手できない() {
    SemesterResult result = new SemesterExamService(new FixedRandom(draws(repeat(0.0), repeat(0.99))))
        .settle(0, ACADEMIC_FOR_50_PERCENT, 0);
    assertTrue(result.courses().stream().noneMatch(CourseResult::pastExamObtained));
  }

  // AC4 境界値: 入手率100%は乱数が1に近くても必ず入手する
  @Test
  void 人脈10以上なら乱数が1に近くても必ず過去問を入手する() {
    SemesterResult result = new SemesterExamService(
        new FixedRandom(draws(repeat(0.9999999), repeat(0.99)))).settle(12, ACADEMIC_FOR_50_PERCENT, 0);
    assertTrue(result.courses().stream().allMatch(CourseResult::pastExamObtained));
  }

  // AC4 境界値: 乱数が確率と等しいときは失敗（確率未満のみ成功）
  @Test
  void 乱数が確率と等しいときは失敗になる() {
    SemesterResult result = new SemesterExamService(new FixedRandom(draws(repeat(0.3), repeat(0.7))))
        .settle(3, ACADEMIC_FOR_50_PERCENT, 0);
    assertTrue(result.courses().stream().noneMatch(CourseResult::pastExamObtained));
    assertTrue(result.courses().stream().noneMatch(CourseResult::passed));
  }

  @Test
  void 単位が負や乱数生成器がnullなら例外になる() {
    assertThrows(IllegalArgumentException.class, () -> service.settle(0, ACADEMIC_FOR_50_PERCENT, -1));
    assertThrows(IllegalArgumentException.class, () -> new SemesterExamService(null));
  }
}
