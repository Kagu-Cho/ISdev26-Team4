package oit.is.team7.isdev26team4.game;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.random.RandomGenerator;

import org.junit.jupiter.api.Test;

import oit.is.team7.isdev26team4.game.MovementService.GameStatus;
import oit.is.team7.isdev26team4.game.MovementService.GameTurnState;
import oit.is.team7.isdev26team4.game.MovementService.LandingEventType;
import oit.is.team7.isdev26team4.game.MovementService.MoveOutcome;
import oit.is.team7.isdev26team4.game.MovementService.PlayerMoveState;
import oit.is.team7.isdev26team4.result.GraduationService.EnrollmentStatus;

class MovementServiceTest {

  private final MovementService service = new MovementService(
      new BoardSquareRepository(BoardSquareTestFixtures.defaultSquares()));

  private static GameTurnState standardFourPlayers(int month, int currentPlayerNumber) {
    return new GameTurnState(
        GameStatus.PLAYING,
        month,
        currentPlayerNumber,
        List.of(
            new PlayerMoveState(1, 1, EnrollmentStatus.ENROLLED, false, 0),
            new PlayerMoveState(2, 15, EnrollmentStatus.ENROLLED, false, 0),
            new PlayerMoveState(3, 44, EnrollmentStatus.ENROLLED, false, 0),
            new PlayerMoveState(4, 50, EnrollmentStatus.ENROLLED, false, 0)));
  }

  @Test
  void moveNormalAndAdvanceToNextPlayerWithoutAdvancingMonth() {
    GameTurnState state = standardFourPlayers(1, 1);

    MoveOutcome outcome = service.moveAndAdvanceTurn(state, 1, 4);

    assertEquals(1, outcome.movedFrom());
    assertEquals(5, outcome.movedTo());
    assertEquals(LandingEventType.NONE, outcome.landingEventType());
    assertFalse(outcome.hasReachedGoal());
    assertEquals(0, outcome.firstGoalMonth());
    assertEquals(2, outcome.nextPlayerNumber());
    assertEquals(1, outcome.nextMonth());
    assertFalse(outcome.roundCompleted());
    assertFalse(outcome.semesterAssessmentDue());
  }

  @Test
  void landingOnExchangeSquareSetsEventExceptSquare50() {
    GameTurnState exchangeState = new GameTurnState(
        GameStatus.PLAYING,
        2,
        1,
        List.of(
            new PlayerMoveState(1, 7, EnrollmentStatus.ENROLLED, false, 0),
            new PlayerMoveState(2, 46, EnrollmentStatus.ENROLLED, false, 0)));

    MoveOutcome atTen = service.moveAndAdvanceTurn(exchangeState, 1, 3);
    assertEquals(10, atTen.movedTo());
    assertEquals(LandingEventType.EVENT, atTen.landingEventType());

    GameTurnState examState = new GameTurnState(
        GameStatus.PLAYING,
        2,
        2,
        exchangeState.players());
    MoveOutcome atFifty = service.moveAndAdvanceTurn(examState, 2, 4);
    assertEquals(50, atFifty.movedTo());
    assertEquals(LandingEventType.NONE, atFifty.landingEventType());
  }

  @Test
  void enrolledPlayerClampsAt100AndRecordsFirstGoalMonthOnce() {
    GameTurnState firstReachState = new GameTurnState(
        GameStatus.PLAYING,
        21,
        1,
        List.of(
            new PlayerMoveState(1, 97, EnrollmentStatus.ENROLLED, false, 0),
            new PlayerMoveState(2, 80, EnrollmentStatus.ENROLLED, false, 0)));

    MoveOutcome firstOutcome = service.moveAndAdvanceTurn(firstReachState, 1, 6);

    assertEquals(100, firstOutcome.movedTo());
    assertEquals(LandingEventType.GOAL, firstOutcome.landingEventType());
    assertTrue(firstOutcome.hasReachedGoal());
    assertEquals(21, firstOutcome.firstGoalMonth());

    GameTurnState alreadyReachedState = new GameTurnState(
        GameStatus.PLAYING,
        22,
        1,
        List.of(
            new PlayerMoveState(1, 100, EnrollmentStatus.ENROLLED, true, 21),
            new PlayerMoveState(2, 82, EnrollmentStatus.ENROLLED, false, 0)));

    MoveOutcome stayOutcome = service.moveAndAdvanceTurn(alreadyReachedState, 1, 5);

    assertEquals(100, stayOutcome.movedTo());
    assertEquals(LandingEventType.NONE, stayOutcome.landingEventType());
    assertTrue(stayOutcome.hasReachedGoal());
    assertEquals(21, stayOutcome.firstGoalMonth());
  }

  @Test
  void remedialPlayerLoopsBetween91And100AndTriggersGoalOnlyWhenLandingOn100() {
    GameTurnState loopPast100 = new GameTurnState(
        GameStatus.PLAYING,
        25,
        1,
        List.of(
            new PlayerMoveState(1, 98, EnrollmentStatus.REMEDIAL, true, 21),
            new PlayerMoveState(2, 95, EnrollmentStatus.REMEDIAL, true, 22)));

    MoveOutcome outcome93 = service.moveAndAdvanceTurn(loopPast100, 1, 5);
    assertEquals(93, outcome93.movedTo());
    assertEquals(LandingEventType.NONE, outcome93.landingEventType());
    assertTrue(outcome93.hasReachedGoal());
    assertEquals(21, outcome93.firstGoalMonth());

    GameTurnState landExact100 = new GameTurnState(
        GameStatus.PLAYING,
        25,
        2,
        loopPast100.players());
    MoveOutcome outcome100 = service.moveAndAdvanceTurn(landExact100, 2, 5);
    assertEquals(100, outcome100.movedTo());
    assertEquals(LandingEventType.GOAL, outcome100.landingEventType());

    GameTurnState from100 = new GameTurnState(
        GameStatus.PLAYING,
        26,
        1,
        List.of(new PlayerMoveState(1, 100, EnrollmentStatus.REMEDIAL, true, 21)));
    MoveOutcome outcome96 = service.moveAndAdvanceTurn(from100, 1, 6);
    assertEquals(96, outcome96.movedTo());
    assertEquals(LandingEventType.NONE, outcome96.landingEventType());
  }

  @Test
  void skipsGraduatedPlayersAndTriggersSemesterAssessmentAtEverySixthMonth() {
    GameTurnState midRoundSkip = new GameTurnState(
        GameStatus.PLAYING,
        6,
        1,
        List.of(
            new PlayerMoveState(1, 40, EnrollmentStatus.ENROLLED, false, 0),
            new PlayerMoveState(2, 100, EnrollmentStatus.GRADUATED, true, 12),
            new PlayerMoveState(3, 60, EnrollmentStatus.ENROLLED, false, 0),
            new PlayerMoveState(4, 100, EnrollmentStatus.GRADUATED, true, 12)));

    MoveOutcome toPlayer3 = service.moveAndAdvanceTurn(midRoundSkip, 1, 1);
    assertEquals(3, toPlayer3.nextPlayerNumber());
    assertEquals(6, toPlayer3.nextMonth());
    assertFalse(toPlayer3.roundCompleted());
    assertFalse(toPlayer3.semesterAssessmentDue());

    GameTurnState endRoundWithGraduatedHead = new GameTurnState(
        GameStatus.PLAYING,
        6,
        3,
        List.of(
            new PlayerMoveState(1, 100, EnrollmentStatus.GRADUATED, true, 12),
            new PlayerMoveState(2, 70, EnrollmentStatus.ENROLLED, false, 0),
            new PlayerMoveState(3, 91, EnrollmentStatus.REMEDIAL, true, 6),
            new PlayerMoveState(4, 100, EnrollmentStatus.GRADUATED, true, 12)));

    MoveOutcome roundEnd = service.moveAndAdvanceTurn(endRoundWithGraduatedHead, 3, 2);
    assertEquals(93, roundEnd.movedTo());
    assertEquals(2, roundEnd.nextPlayerNumber());
    assertEquals(7, roundEnd.nextMonth());
    assertTrue(roundEnd.roundCompleted());
    assertTrue(roundEnd.semesterAssessmentDue());
  }

  @Test
  void moveWithRandomDiceUsesInjectedGeneratorRange1To6() {
    MovementService fixedDiceService = new MovementService(new RandomGenerator() {
      @Override
      public long nextLong() {
        return 0L;
      }

      @Override
      public int nextInt(int origin, int bound) {
        assertEquals(1, origin);
        assertEquals(7, bound);
        return 6;
      }
    }, new BoardSquareRepository(BoardSquareTestFixtures.defaultSquares()));

    MoveOutcome outcome = fixedDiceService.moveWithRandomDice(standardFourPlayers(1, 1), 1);
    assertEquals(6, outcome.rolledNumber());
    assertEquals(7, outcome.movedTo());
  }

  @Test
  void rejectsInvalidDiceTurnStatusOrGraduatedActor() {
    GameTurnState playing = standardFourPlayers(1, 1);

    assertThrows(IllegalArgumentException.class, () -> service.moveAndAdvanceTurn(playing, 1, 0));
    assertThrows(IllegalArgumentException.class, () -> service.moveAndAdvanceTurn(playing, 1, 7));
    assertThrows(IllegalArgumentException.class, () -> service.moveAndAdvanceTurn(playing, 2, 3));
    assertThrows(IllegalArgumentException.class, () -> service.moveAndAdvanceTurn(null, 1, 3));
    assertThrows(IllegalArgumentException.class,
        () -> new GameTurnState(GameStatus.PLAYING, 1, 0, playing.players()));

    GameTurnState waiting = new GameTurnState(GameStatus.WAITING, 1, 1, playing.players());
    assertThrows(IllegalArgumentException.class, () -> service.moveAndAdvanceTurn(waiting, 1, 3));

    GameTurnState finished = new GameTurnState(GameStatus.FINISHED, 12, 0, playing.players());
    assertThrows(IllegalArgumentException.class, () -> service.moveAndAdvanceTurn(finished, 0, 3));

    GameTurnState graduatedActor = new GameTurnState(
        GameStatus.PLAYING,
        12,
        1,
        List.of(new PlayerMoveState(1, 100, EnrollmentStatus.GRADUATED, true, 12)));
    assertThrows(IllegalArgumentException.class, () -> service.moveAndAdvanceTurn(graduatedActor, 1, 3));
  }

  @Test
  void followsReplacedSquareTypesFromSharedRepository() {
    // 標準盤面をベースに、マス10をSTUDY、マス12をEVENTへ変更した差し替え盤面を用意する
    List<BoardSquare> customSquares = new ArrayList<>(BoardSquareTestFixtures.defaultSquares());
    BoardSquare square10 = customSquares.get(9);
    customSquares.set(9, new BoardSquare(10, square10.x(), square10.y(), "特別講義", BoardSquare.TYPE_STUDY));
    BoardSquare square12 = customSquares.get(11);
    customSquares.set(11, new BoardSquare(12, square12.x(), square12.y(), "臨時大学祭", BoardSquare.TYPE_EVENT));

    MovementService customService = new MovementService(new BoardSquareRepository(customSquares));

    GameTurnState state = new GameTurnState(
        GameStatus.PLAYING,
        3,
        1,
        List.of(
            new PlayerMoveState(1, 7, EnrollmentStatus.ENROLLED, false, 0),
            new PlayerMoveState(2, 7, EnrollmentStatus.ENROLLED, false, 0)));

    // 変更後のマス10（STUDY）に止まった場合は EVENT にならず NONE になる
    MoveOutcome outcomeAt10 = customService.moveAndAdvanceTurn(state, 1, 3);
    assertEquals(10, outcomeAt10.movedTo());
    assertEquals(LandingEventType.NONE, outcomeAt10.landingEventType());

    // 変更後のマス12（EVENT）に止まった場合は計算式ではなくマス種別に従って EVENT になる
    GameTurnState nextTurnState = new GameTurnState(
        GameStatus.PLAYING,
        3,
        2,
        state.players());
    MoveOutcome outcomeAt12 = customService.moveAndAdvanceTurn(nextTurnState, 2, 5);
    assertEquals(12, outcomeAt12.movedTo());
    assertEquals(LandingEventType.EVENT, outcomeAt12.landingEventType());
  }

  @Test
  void clampsAndDetectsGoalUsingCustomMaxSquareFromRepository() {
    // 欠番のない 1〜20 マスの連番カスタム盤面を用意する（20 が GOAL）
    List<BoardSquare> shortBoard = new ArrayList<>();
    for (int id = 1; id <= 20; id++) {
      String type;
      String name;
      if (id == 1) {
        type = BoardSquare.TYPE_START;
        name = "入学";
      } else if (id == 20) {
        type = BoardSquare.TYPE_GOAL;
        name = "早期卒業";
      } else {
        type = BoardSquare.TYPE_STUDY;
        name = "講義";
      }
      shortBoard.add(new BoardSquare(id, id * 50, 500, name, type));
    }
    MovementService shortBoardService = new MovementService(new BoardSquareRepository(shortBoard));

    GameTurnState startState = new GameTurnState(
        GameStatus.PLAYING,
        1,
        1,
        List.of(new PlayerMoveState(1, 1, EnrollmentStatus.ENROLLED, false, 0)));
    MoveOutcome stepFromStart = shortBoardService.moveAndAdvanceTurn(startState, 1, 1);
    assertEquals(2, stepFromStart.movedTo());
    assertEquals(LandingEventType.NONE, stepFromStart.landingEventType());

    GameTurnState nearGoalState = new GameTurnState(
        GameStatus.PLAYING,
        10,
        1,
        List.of(new PlayerMoveState(1, 18, EnrollmentStatus.ENROLLED, false, 0)));
    MoveOutcome goalOutcome = shortBoardService.moveAndAdvanceTurn(nearGoalState, 1, 5);
    assertEquals(20, goalOutcome.movedTo());
    assertEquals(LandingEventType.GOAL, goalOutcome.landingEventType());
    assertTrue(goalOutcome.hasReachedGoal());
    assertEquals(10, goalOutcome.firstGoalMonth());

    GameTurnState remedialOnShortBoard = new GameTurnState(
        GameStatus.PLAYING,
        10,
        1,
        List.of(new PlayerMoveState(1, 18, EnrollmentStatus.REMEDIAL, true, 5)));
    assertThrows(IllegalArgumentException.class,
        () -> shortBoardService.moveAndAdvanceTurn(remedialOnShortBoard, 1, 3));
  }

  @Test
  void rejectsNonContiguousOrInvalidBoardSquaresInRepository() {
    assertThrows(IllegalArgumentException.class,
      () -> new BoardSquareRepository((List<BoardSquare>) null));
    assertThrows(IllegalArgumentException.class, () -> new BoardSquareRepository(List.of()));

    // 欠番を含む盤面（1, 3）は移動先計算と整合しないためコンストラクタで拒否する
    List<BoardSquare> gappedBoard = List.of(
        new BoardSquare(1, 100, 500, "入学", BoardSquare.TYPE_START),
        new BoardSquare(3, 300, 500, "卒業", BoardSquare.TYPE_GOAL));
    assertThrows(IllegalArgumentException.class, () -> new BoardSquareRepository(gappedBoard));

    // 1始まりでない盤面（2, 3）も拒否する
    List<BoardSquare> notStartingAtOne = List.of(
        new BoardSquare(2, 200, 500, "講義", BoardSquare.TYPE_STUDY),
        new BoardSquare(3, 300, 500, "卒業", BoardSquare.TYPE_GOAL));
    assertThrows(IllegalArgumentException.class, () -> new BoardSquareRepository(notStartingAtOne));

    // 順不同の盤面（2, 1）も拒否する
    List<BoardSquare> outOfOrder = List.of(
        new BoardSquare(2, 200, 500, "卒業", BoardSquare.TYPE_GOAL),
        new BoardSquare(1, 100, 500, "入学", BoardSquare.TYPE_START));
    assertThrows(IllegalArgumentException.class, () -> new BoardSquareRepository(outOfOrder));

    // 重複ID（1, 1）も拒否する
    List<BoardSquare> duplicateId = List.of(
        new BoardSquare(1, 100, 500, "入学", BoardSquare.TYPE_START),
        new BoardSquare(1, 200, 500, "講義", BoardSquare.TYPE_STUDY));
    assertThrows(IllegalArgumentException.class, () -> new BoardSquareRepository(duplicateId));
  }
}
