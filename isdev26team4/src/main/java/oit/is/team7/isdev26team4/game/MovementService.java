package oit.is.team7.isdev26team4.game;

import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.random.RandomGenerator;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import oit.is.team7.isdev26team4.result.GraduationService.EnrollmentStatus;

/**
 * サイコロの出目生成と移動先・到着種別・次手番・月進行を判定する純粋計算サービス（Issue #7 / #29）。
 * 盤面マスの種別判定は BoardSquareRepository を参照し、サービス内に固定のマス番号計算式を持たない。
 * 月次行動効果（#8）、過去問・科目合否（#9）、卒業・留年判定（#10）、DB保存（#11）は呼び出し側が扱う。
 */
@Service
public class MovementService {

  public static final int MIN_SQUARE_ID = 1;
  public static final int MAX_SQUARE_ID = BoardSquareRepository.DEFAULT_SQUARE_COUNT;
  public static final int REMEDIAL_LOOP_START = 91;
  public static final int MIN_DICE = 1;
  public static final int MAX_DICE = 6;
  public static final int MIN_PLAYER_NUMBER = 1;
  public static final int MAX_PLAYER_NUMBER = 4;
  public static final int SEMESTER_INTERVAL_MONTHS = 6;

  public enum GameStatus {
    WAITING, PLAYING, FINISHED
  }

  /**
   * 移動後の到着イベント種別。
   * EVENT は docs/game-api.md の "交流" に対応するため、#12 のAPI応答変換時に "交流" へ変換する。
   * GOAL は新たに GOAL マスへ到着したとき（movedFrom != movedTo）のみ返す。
   */
  public enum LandingEventType {
    NONE, EVENT, GOAL, HAPPENING
  }

  /**
   * 移動と手番判定に必要な参加者1人分の状態。
   * firstGoalMonth は未到達時は0、到達後は初回到達月（1以上）を保持する。
   */
  public record PlayerMoveState(
      int playerNumber,
      int squareId,
      EnrollmentStatus enrollmentStatus,
      boolean hasReachedGoal,
      int firstGoalMonth) {
    public PlayerMoveState {
      if (playerNumber < MIN_PLAYER_NUMBER || playerNumber > MAX_PLAYER_NUMBER) {
        throw new IllegalArgumentException("playerNumberは1〜4で指定してください");
      }
      if (squareId < MIN_SQUARE_ID || squareId > MAX_SQUARE_ID) {
        throw new IllegalArgumentException("squareIdは1〜100で指定してください");
      }
      if (enrollmentStatus == null) {
        throw new IllegalArgumentException("enrollmentStatusは必須です");
      }
      if (firstGoalMonth < 0 || (!hasReachedGoal && firstGoalMonth != 0)
          || (hasReachedGoal && firstGoalMonth == 0)) {
        throw new IllegalArgumentException("hasReachedGoalとfirstGoalMonthの整合が不正です");
      }
    }
  }

  /**
   * 移動・手番判定の対象となるゲーム状態。
   * players の並び順を手番順（時計回り固定）として扱う。
   */
  public record GameTurnState(
      GameStatus status,
      int month,
      int currentPlayerNumber,
      List<PlayerMoveState> players) {
    public GameTurnState {
      if (status == null) {
        throw new IllegalArgumentException("statusは必須です");
      }
      if (month < 1) {
        throw new IllegalArgumentException("monthは1以上で指定してください");
      }
      if (players == null || players.isEmpty() || players.size() > MAX_PLAYER_NUMBER) {
        throw new IllegalArgumentException("playersは1〜4人で指定してください");
      }
      players = List.copyOf(players);
      Set<Integer> seenNumbers = new HashSet<>();
      for (PlayerMoveState player : players) {
        if (player == null || !seenNumbers.add(player.playerNumber())) {
          throw new IllegalArgumentException("playersに重複またはnullがあります");
        }
      }
      // 試合終了時（FINISHED）は手番なしとして0を許可し、進行中（PLAYING）は1〜4のみを許可する
      int minCurrent;
      if (status == GameStatus.PLAYING) {
        minCurrent = MIN_PLAYER_NUMBER;
      } else {
        minCurrent = 0;
      }
      if (currentPlayerNumber < minCurrent || currentPlayerNumber > MAX_PLAYER_NUMBER) {
        throw new IllegalArgumentException("currentPlayerNumberが不正です");
      }
    }
  }

  /**
   * 移動および手番更新の計算結果。
   * roundCompleted=true のとき、当月の全未卒業者が手番を終えたことを表す。
   */
  public record MoveOutcome(
      int actorPlayerNumber,
      int rolledNumber,
      int movedFrom,
      int movedTo,
      LandingEventType landingEventType,
      boolean hasReachedGoal,
      int firstGoalMonth,
      int nextPlayerNumber,
      int nextMonth,
      boolean roundCompleted,
      boolean semesterAssessmentDue) {
  }

  private final RandomGenerator random;
  private final BoardSquareRepository boardSquareRepository;

  public MovementService() {
    this(new Random(), new BoardSquareRepository());
  }

  /** テストでサイコロ出目乱数を固定するためのコンストラクタ。 */
  public MovementService(RandomGenerator random) {
    this(random, new BoardSquareRepository());
  }

  /** Spring DI およびテストで盤面マスリポジトリを差し替えるためのコンストラクタ。 */
  @Autowired
  public MovementService(BoardSquareRepository boardSquareRepository) {
    this(new Random(), boardSquareRepository);
  }

  /** テストでサイコロ乱数と盤面マスデータの両方を差し替えるためのコンストラクタ。 */
  public MovementService(RandomGenerator random, BoardSquareRepository boardSquareRepository) {
    if (random == null) {
      throw new IllegalArgumentException("乱数生成器は必須です");
    }
    if (boardSquareRepository == null) {
      throw new IllegalArgumentException("盤面マスリポジトリは必須です");
    }
    this.random = random;
    this.boardSquareRepository = boardSquareRepository;
  }

  /** 6面サイコロの出目（1〜6）を生成する。 */
  /** マスの種類を返す（良い・悪いマスの効果を TurnService で判定するため）。 */
  public String squareTypeAt(int squareId) {
    return boardSquareRepository.findById(squareId).map(BoardSquare::type).orElse("");
  }

  public int rollDice() {
    return random.nextInt(MIN_DICE, MAX_DICE + 1);
  }

  /** サーバー側で生成した6面サイコロを用いて移動と次手番を計算する。 */
  public MoveOutcome moveWithRandomDice(GameTurnState state, int actorPlayerNumber) {
    return moveAndAdvanceTurn(state, actorPlayerNumber, rollDice());
  }

  /**
   * 固定の出目を指定して移動先・到着種別・次手番・月進行を計算する（入力状態は変更しない）。
   */
  public MoveOutcome moveAndAdvanceTurn(GameTurnState state, int actorPlayerNumber, int rolledNumber) {
    if (state == null) {
      throw new IllegalArgumentException("ゲーム状態は必須です");
    }
    if (rolledNumber < MIN_DICE || rolledNumber > MAX_DICE) {
      throw new IllegalArgumentException("サイコロの出目は1〜6で指定してください");
    }
    if (state.status() != GameStatus.PLAYING) {
      throw new IllegalArgumentException("進行中(PLAYING)のゲームのみ移動できます");
    }
    if (actorPlayerNumber != state.currentPlayerNumber()) {
      throw new IllegalArgumentException("現在の手番参加者ではありません");
    }

    int actorIndex = findPlayerIndex(state.players(), actorPlayerNumber);
    PlayerMoveState actor = state.players().get(actorIndex);
    if (actor.enrollmentStatus() == EnrollmentStatus.GRADUATED) {
      throw new IllegalArgumentException("卒業済み参加者は移動できません");
    }

    int maxSquareId = boardSquareRepository.getMaxSquareId();
    int movedFrom = actor.squareId();
    if (movedFrom > maxSquareId) {
      throw new IllegalArgumentException("現在位置が盤面の最大マスを超えています");
    }

    int movedTo = computeNextSquare(movedFrom, rolledNumber, actor.enrollmentStatus(), maxSquareId);
    BoardSquare destinationSquare = boardSquareRepository.findById(movedTo)
        .orElseThrow(() -> new IllegalStateException("移動先マスが盤面定義に存在しません: " + movedTo));

    boolean arrivedAtGoalSquare = destinationSquare.isGoal();
    boolean reachedGoal = actor.hasReachedGoal() || arrivedAtGoalSquare;
    int firstGoalMonth = resolveFirstGoalMonth(actor, arrivedAtGoalSquare, state.month());
    LandingEventType landingEventType = resolveLandingEvent(movedFrom, destinationSquare, actor.enrollmentStatus());

    int nextInRoundIndex = findNextActiveIndex(state.players(), actorIndex + 1, state.players().size());
    boolean roundCompleted = nextInRoundIndex < 0;

    // 当月内の残り手番者がいればその人へ、全員終了していれば先頭から次の未卒業者へ手番を回す
    int nextIndex;
    if (roundCompleted) {
      nextIndex = findNextActiveIndex(state.players(), 0, actorIndex + 1);
    } else {
      nextIndex = nextInRoundIndex;
    }

    int nextPlayerNumber = state.players().get(nextIndex).playerNumber();

    // 全未卒業者の手番が1周したときだけ、月を1か月進める
    int nextMonth;
    if (roundCompleted) {
      nextMonth = state.month() + 1;
    } else {
      nextMonth = state.month();
    }
    boolean semesterAssessmentDue = roundCompleted && (state.month() % SEMESTER_INTERVAL_MONTHS == 0);

    return new MoveOutcome(
        actorPlayerNumber,
        rolledNumber,
        movedFrom,
        movedTo,
        landingEventType,
        reachedGoal,
        firstGoalMonth,
        nextPlayerNumber,
        nextMonth,
        roundCompleted,
        semesterAssessmentDue);
  }

  private static int resolveFirstGoalMonth(
      PlayerMoveState actor, boolean arrivedAtGoalSquare, int currentMonth) {
    // すでに以前のターンでゴール到達済みなら、初回到達月を変更せずそのまま引き継ぐ
    if (actor.hasReachedGoal()) {
      return actor.firstGoalMonth();
    }
    // 今回初めてゴールマスに到達した場合のみ、現在の月を初回到達月として記録する
    if (arrivedAtGoalSquare) {
      return currentMonth;
    }
    return 0;
  }

  private static int computeNextSquare(
      int currentSquare, int rolledNumber, EnrollmentStatus enrollment, int maxSquareId) {
    // 通常在籍中は最終マス（通常100）を超えないように上限で止める
    if (enrollment != EnrollmentStatus.REMEDIAL) {
      return Math.min(maxSquareId, currentSquare + rolledNumber);
    }

    // 留年周回は 91〜最終マス（100）を前提とするため、91マス未満の盤面では実行できない
    if (maxSquareId < REMEDIAL_LOOP_START) {
      throw new IllegalArgumentException("留年周回には91マス以上の盤面が必要です");
    }

    // 留年中は 91〜最終マス（100）の区間を1歩ずつ周回する
    int pos = currentSquare;
    for (int step = 0; step < rolledNumber; step++) {
      if (pos >= maxSquareId) {
        pos = REMEDIAL_LOOP_START;
      } else {
        pos = pos + 1;
      }
    }
    return pos;
  }

  private static LandingEventType resolveLandingEvent(
      int movedFrom, BoardSquare destinationSquare, EnrollmentStatus enrollment) {
    // ゴールマスに到着したときは、新たに到達したターンだけ GOAL とする（滞在し続けている場合は NONE）
    if (destinationSquare.isGoal()) {
      if (movedFrom != destinationSquare.id()) {
        return LandingEventType.GOAL;
      }
      return LandingEventType.NONE;
    }
    // 留年中は周回専用のため交流イベントを発生させず、通常在籍中のみ共通マスの種別で判定する
    if (enrollment != EnrollmentStatus.REMEDIAL && destinationSquare.isEvent()) {
      return LandingEventType.EVENT;
    }
    // ハプニングマスは留年中（周回区間の95・98）も出来事が起きる
    if (destinationSquare.isHappening()) {
      return LandingEventType.HAPPENING;
    }
    return LandingEventType.NONE;
  }

  private static int findPlayerIndex(List<PlayerMoveState> players, int playerNumber) {
    for (int i = 0; i < players.size(); i++) {
      if (players.get(i).playerNumber() == playerNumber) {
        return i;
      }
    }
    throw new IllegalArgumentException("指定された参加者が見つかりません");
  }

  private static int findNextActiveIndex(List<PlayerMoveState> players, int fromInclusive, int toExclusive) {
    for (int i = fromInclusive; i < toExclusive; i++) {
      if (players.get(i).enrollmentStatus() != EnrollmentStatus.GRADUATED) {
        return i;
      }
    }
    return -1;
  }
}
