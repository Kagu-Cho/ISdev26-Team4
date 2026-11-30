package oit.is.team7.isdev26team4.result;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import oit.is.team7.isdev26team4.result.GraduationService.EnrollmentStatus;
import oit.is.team7.isdev26team4.result.GraduationService.StudentStatus;
import oit.is.team7.isdev26team4.result.ResultController.GameResultSource;
import oit.is.team7.isdev26team4.result.ResultController.GameResultState;
import oit.is.team7.isdev26team4.result.ResultController.GameStatus;
import oit.is.team7.isdev26team4.result.ResultController.ParticipantResult;

/** #11・#12との接続前に結果画面を起動確認するための固定データ。 */
@Component
@Profile("result-preview")
class PreviewGameResultSource implements GameResultSource {
  private static final UUID GAME_ID = new UUID(0, 1);
  private static final GameResultState RESULT = new GameResultState(GAME_ID, GameStatus.FINISHED,
      Set.of("user"), List.of(
          new ParticipantResult(new UUID(1, 1), 1, "学生A", false,
              new StudentStatus(128, 0, EnrollmentStatus.GRADUATED, 1, 8)),
          new ParticipantResult(new UUID(1, 2), 2, "CPU 1", true,
              new StudentStatus(126, 0, EnrollmentStatus.GRADUATED, 2, 8)),
          new ParticipantResult(new UUID(1, 3), 3, "CPU 2", true,
              new StudentStatus(124, 1, EnrollmentStatus.GRADUATED, 3, 9)),
          new ParticipantResult(new UUID(1, 4), 4, "CPU 3", true,
              new StudentStatus(122, 1, EnrollmentStatus.REMEDIAL, 0, 9), true)));

  @Override
  public Optional<GameResultState> find(UUID gameId) {
    return GAME_ID.equals(gameId) ? Optional.of(RESULT) : Optional.empty();
  }
}
