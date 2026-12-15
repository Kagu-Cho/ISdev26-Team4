package oit.is.team7.isdev26team4.result;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import oit.is.team7.isdev26team4.game.GameRepository;
import oit.is.team7.isdev26team4.game.GameRepository.GameState;
import oit.is.team7.isdev26team4.game.GameRepository.PlayerState;
import oit.is.team7.isdev26team4.game.MovementService;
import oit.is.team7.isdev26team4.result.GraduationService.EnrollmentStatus;
import oit.is.team7.isdev26team4.result.ResultController.GameResultState;
import oit.is.team7.isdev26team4.result.ResultController.GameStatus;
import oit.is.team7.isdev26team4.result.ResultController.ParticipantResult;

/** 変換だけを確かめるため、DB を使わず GameRepository をモックにする。 */
@DisplayName("Issue #36 GameRepository → GameResultSource 変換")
class RepositoryGameResultSourceTest {
  private static final UUID GAME = UUID.randomUUID();
  private final GameRepository repository = mock(GameRepository.class);
  private final RepositoryGameResultSource source = new RepositoryGameResultSource(repository);

  private static PlayerState player(int number, String login, EnrollmentStatus enrollment, int credits,
      int repeats, int rank, boolean worst) {
    return new PlayerState(new UUID(1, number), number, login, login == null ? "CPU " + number : login,
        100, credits, 50, 0, 10000, login == null, false, enrollment, repeats, true, 40, rank, worst, 36);
  }

  private static GameState game(MovementService.GameStatus status, List<PlayerState> players) {
    return new GameState(GAME, status, 48, 1,
        players.stream().map(PlayerState::participantId).toList(), players, 7);
  }

  @Test
  @DisplayName("AC1 保存済みの順位・単位・留年回数・ワースト・状態をそのまま渡す")
  void convertsSavedValues() {
    when(repository.findById(GAME)).thenReturn(Optional.of(game(MovementService.GameStatus.FINISHED, List.of(
        player(1, "alice", EnrollmentStatus.GRADUATED, 126, 1, 2, false),
        player(2, null, EnrollmentStatus.REMEDIAL, 98, 2, 0, true)))));

    GameResultState state = source.find(GAME).orElseThrow();

    assertEquals(GAME, state.gameId());
    assertEquals(GameStatus.FINISHED, state.status());
    ParticipantResult alice = state.players().get(0);
    assertEquals(new UUID(1, 1), alice.participantId());
    assertEquals("alice", alice.displayName());
    assertFalse(alice.cpu());
    assertEquals(126, alice.status().credits());
    assertEquals(1, alice.status().repeatYears());
    assertEquals(EnrollmentStatus.GRADUATED, alice.status().enrollment());
    assertEquals(2, alice.status().graduationRank());
    assertEquals(36, alice.status().lastAssessmentNumber());
    assertFalse(alice.worst());
    ParticipantResult cpu = state.players().get(1);
    assertTrue(cpu.cpu());
    assertEquals(EnrollmentStatus.REMEDIAL, cpu.status().enrollment());
    assertEquals(0, cpu.status().graduationRank());
    assertTrue(cpu.worst());
  }

  @Test
  @DisplayName("AC2 allowedUsernames には人間参加者の loginName だけが入る")
  void allowsOnlyHumanParticipants() {
    when(repository.findById(GAME)).thenReturn(Optional.of(game(MovementService.GameStatus.PLAYING, List.of(
        player(1, "alice", EnrollmentStatus.ENROLLED, 0, 0, 0, false),
        player(2, null, EnrollmentStatus.ENROLLED, 0, 0, 0, false),
        player(3, "bob", EnrollmentStatus.ENROLLED, 0, 0, 0, false),
        player(4, null, EnrollmentStatus.ENROLLED, 0, 0, 0, false)))));

    assertEquals(Set.of("alice", "bob"), source.find(GAME).orElseThrow().allowedUsernames());
  }

  @Test
  @DisplayName("MovementService.GameStatus の全値を同名の ResultController.GameStatus に変換できる")
  void convertsEveryStatus() {
    // 片方にだけ値が追加されたら、このテストが失敗して気付ける
    for (MovementService.GameStatus status : MovementService.GameStatus.values()) {
      assertEquals(status.name(), RepositoryGameResultSource.toResultStatus(status).name());
    }
  }

  @Test
  @DisplayName("保存されていない試合は空を返す（Controller が404にする）")
  void returnsEmptyWhenGameIsMissing() {
    when(repository.findById(GAME)).thenReturn(Optional.empty());
    assertTrue(source.find(GAME).isEmpty());
  }
}
