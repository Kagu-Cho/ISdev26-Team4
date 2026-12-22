package oit.is.team7.isdev26team4.event;

import java.util.List;
import java.util.random.RandomGenerator;

/**
 * ハプニングマスで引く出来事カードの一覧と、重み付きの抽選（Issue #64）。
 * 効果の適用（学力・所持金の範囲チェックなど）は TurnService が行う。
 */
public final class HappeningService {

  /**
   * 出来事1枚分。weight は出やすさ（ふつう2、やや少ない1.5、まれ0.5）。
   * academic・money・connections はすぐ反映する増減。
   * passRateBonus・pastExams・dropCourses は「次の半期」だけ効く補正。
   */
  public record Happening(
      String name,
      String effect,
      double weight,
      int academic,
      int money,
      int connections,
      int passRateBonus,
      int pastExams,
      int dropCourses) {
  }

  public static final List<Happening> DECK = List.of(
      new Happening("急にすべてを理解した", "学力+15", 2, 15, 0, 0, 0, 0, 0),
      new Happening("教授に質問して褒められた", "次の半期の合格率+10", 2, 0, 0, 0, 10, 0, 0),
      new Happening("先輩から過去問をもらった", "次の半期、1科目は過去問あり", 1.5, 0, 0, 0, 0, 1, 0),
      new Happening("親の機嫌がいい", "所持金+30,000円", 2, 0, 30000, 0, 0, 0, 0),
      new Happening("先輩にラーメンに誘われた", "所持金-3,000円・人脈+1", 2, 0, -3000, 1, 0, 0, 0),
      new Happening("シフトに入りすぎた", "所持金+20,000円・学力-5", 1.5, -5, 20000, 0, 0, 0, 0),
      new Happening("レポートを出し忘れた", "次の半期の合格率-10", 2, 0, 0, 0, -10, 0, 0),
      new Happening("飲み会で寝過ごした", "学力-5", 2, -5, 0, 0, 0, 0, 0),
      new Happening("スマホの画面を割った", "所持金-20,000円", 2, 0, -20000, 0, 0, 0, 0),
      new Happening("禁止行為で落単", "次の半期の合格科目-1", 0.5, 0, 0, 0, 0, 0, 1));

  private static final double TOTAL_WEIGHT = DECK.stream().mapToDouble(Happening::weight).sum();

  private HappeningService() {
  }

  /** 乱数を1回使って、重みに応じて1枚引く。 */
  public static Happening draw(RandomGenerator random) {
    double point = random.nextDouble() * TOTAL_WEIGHT;
    for (Happening happening : DECK) {
      point -= happening.weight();
      if (point < 0) {
        return happening;
      }
    }
    return DECK.getLast();
  }
}
