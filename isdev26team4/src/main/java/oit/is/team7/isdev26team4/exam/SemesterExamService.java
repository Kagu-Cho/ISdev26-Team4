package oit.is.team7.isdev26team4.exam;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.random.RandomGenerator;

import org.springframework.stereotype.Service;

/**
 * 半期末の過去問入手判定・科目別合否・獲得単位を計算する（ゲームルール共有仕様 4.2・4.3）。
 * 判定を行う月の決定（#12）、卒業・留年判定（#10）、状態の保存（#11）は扱わない。
 * 入力を変更せず、判定結果を新しい値として返す。
 */
@Service
public class SemesterExamService {

  public static final int COURSES_PER_SEMESTER = 8;
  public static final int CREDITS_PER_COURSE = 2;
  // 確率はパーセントの整数で持ち、最後に100で割る（3 × 0.10 が 0.30000000000000004 になる誤差を避ける）
  public static final int PAST_EXAM_PERCENT_PER_CONNECTION = 10;
  public static final int MAX_PAST_EXAM_PERCENT = 100;
  // 合格率 = 40% + 学力 × 0.5%（過去問ありは+20ポイント）。上限95%
  public static final int BASE_PASS_PERCENT = 40;
  public static final double PASS_PERCENT_PER_ACADEMIC = 0.5;
  public static final int PAST_EXAM_BONUS_PERCENT = 20;
  public static final int MAX_PASS_PERCENT = 95;
  // 集中講義: 半期判定のときに1科目50,000円で受けられる。1半期に最大2科目
  public static final int INTENSIVE_COURSE_FEE = 50000;
  public static final int MAX_INTENSIVE_COURSES = 2;

  /** 科目ごとの判定結果。courseNumber は1〜8（集中講義を受けた場合は最大10）。 */
  public record CourseResult(int courseNumber, boolean pastExamObtained, boolean passed) {
  }

  /** 半期の判定結果。totalCredits は判定前の単位に earnedCredits を加えた値。 */
  public record SemesterResult(List<CourseResult> courses, int earnedCredits, int totalCredits) {
    public SemesterResult {
      courses = List.copyOf(courses);
    }
  }

  private final RandomGenerator random;

  public SemesterExamService() {
    this(new Random());
  }

  /** テストで乱数列を固定するためのコンストラクタ。 */
  public SemesterExamService(RandomGenerator random) {
    if (random == null) {
      throw new IllegalArgumentException("乱数生成器は必須です");
    }
    this.random = random;
  }

  /** 過去問入手率 = min(100%, 人脈 × 10%)。 */
  public double pastExamRate(int connections) {
    if (connections < 0) {
      throw new IllegalArgumentException("人脈は0以上です");
    }
    // 人脈が大きくても掛け算で桁あふれしないよう、上限に達する人脈で先に打ち切る
    int capped = Math.min(connections, MAX_PAST_EXAM_PERCENT / PAST_EXAM_PERCENT_PER_CONNECTION);
    return Math.min(MAX_PAST_EXAM_PERCENT, capped * PAST_EXAM_PERCENT_PER_CONNECTION) / 100.0;
  }

  /**
   * 合格率 = 40% + 学力 × 0.5%。過去問を入手した科目は+20ポイント。上限は95%。
   * 例: 学力100・過去問なしで90%、学力0で40%、学力100・過去問ありで95%（上限）。
   */
  public double passRate(int academic, boolean pastExamObtained) {
    return passRate(academic, pastExamObtained, 0);
  }

  /** bonusPercent はハプニングによる次の半期の補正（例: +10、-10）。結果は0〜95%に収める。 */
  public double passRate(int academic, boolean pastExamObtained, int bonusPercent) {
    if (academic < 0 || academic > 100) {
      throw new IllegalArgumentException("学力は0〜100です");
    }
    double percent = BASE_PASS_PERCENT + academic * PASS_PERCENT_PER_ACADEMIC + bonusPercent;
    if (pastExamObtained) {
      percent += PAST_EXAM_BONUS_PERCENT;
    }
    return Math.max(0, Math.min(percent, MAX_PASS_PERCENT)) / 100.0;
  }

  /**
   * 仕様の判定順（履修科目の確定 → 過去問入手判定 → 科目別合否 → 単位加算）に従う。
   * 乱数は先に全科目分の過去問判定、次に全科目分の合否判定の順で1回ずつ使う。
   * 乱数が確率未満なら成功とする。
   */
  public SemesterResult settle(int connections, int academic, int currentCredits) {
    return settle(connections, academic, currentCredits, COURSES_PER_SEMESTER);
  }

  /** 科目数を指定して判定する。集中講義を受けた場合は 8 + 集中講義の科目数（最大10）。 */
  public SemesterResult settle(int connections, int academic, int currentCredits, int courseCount) {
    return settle(connections, academic, currentCredits, courseCount, 0, 0, 0);
  }

  /**
   * ハプニングによる次の半期の補正も反映して判定する（Issue #64）。
   * passRateBonus: 合格率の補正（ポイント）。guaranteedPastExams: 先頭から何科目を過去問ありにするか。
   * dropCourses: 合格した科目のうち、後ろから何科目を不合格にするか（落単）。
   */
  public SemesterResult settle(int connections, int academic, int currentCredits, int courseCount,
      int passRateBonus, int guaranteedPastExams, int dropCourses) {
    if (currentCredits < 0) {
      throw new IllegalArgumentException("単位は0以上です");
    }
    if (courseCount < COURSES_PER_SEMESTER || courseCount > COURSES_PER_SEMESTER + MAX_INTENSIVE_COURSES) {
      throw new IllegalArgumentException("科目数は8〜10です");
    }
    double examRate = pastExamRate(connections);
    // 学力の範囲チェックを乱数を使う前に済ませる
    passRate(academic, false);

    boolean[] pastExams = new boolean[courseCount];
    for (int i = 0; i < courseCount; i++) {
      pastExams[i] = random.nextDouble() < examRate || i < guaranteedPastExams;
    }

    boolean[] passed = new boolean[courseCount];
    for (int i = 0; i < courseCount; i++) {
      passed[i] = random.nextDouble() < passRate(academic, pastExams[i], passRateBonus);
    }
    // 落単: 合格した科目を後ろから dropCourses 科目だけ不合格にする
    int toDrop = dropCourses;
    for (int i = courseCount - 1; i >= 0 && toDrop > 0; i--) {
      if (passed[i]) {
        passed[i] = false;
        toDrop--;
      }
    }

    List<CourseResult> courses = new ArrayList<>();
    int earned = 0;
    for (int i = 0; i < courseCount; i++) {
      if (passed[i]) {
        earned += CREDITS_PER_COURSE;
      }
      courses.add(new CourseResult(i + 1, pastExams[i], passed[i]));
    }
    return new SemesterResult(courses, earned, currentCredits + earned);
  }
}
