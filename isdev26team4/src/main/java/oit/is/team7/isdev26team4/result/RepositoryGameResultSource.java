package oit.is.team7.isdev26team4.result;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import oit.is.team7.isdev26team4.game.GameRepository;
import oit.is.team7.isdev26team4.game.GameRepository.GameState;
import oit.is.team7.isdev26team4.game.GameRepository.PlayerState;
import oit.is.team7.isdev26team4.game.MovementService;
import oit.is.team7.isdev26team4.result.GraduationService.StudentStatus;
import oit.is.team7.isdev26team4.result.ResultController.GameResultSource;
import oit.is.team7.isdev26team4.result.ResultController.GameResultState;
import oit.is.team7.isdev26team4.result.ResultController.GameStatus;
import oit.is.team7.isdev26team4.result.ResultController.ParticipantResult;

/**
 * GameRepository（#11）に保存された試合状態を、結果画面（#13）が読む GameResultState に変換する（#36）。
 *
 * <p>読み取りと型の詰め替えだけを行う。順位の採番・卒業判定・FINISHED への更新はしない。
 * 結果が確定しているかどうかは ResultController 側で保存値から判定するため、ここでは値を補正しない。
 *
 * <p>{@code result-preview} Profile では固定データの PreviewGameResultSource が有効になる。
 * 両方が Bean になると ObjectProvider#getIfAvailable が「候補が2つある」という例外を投げるため、
 * そのプロファイルではこのクラスを無効にする。
 */
@Component
@Profile("!result-preview")
class RepositoryGameResultSource implements GameResultSource {

  private final GameRepository repository;

  RepositoryGameResultSource(GameRepository repository) {
    this.repository = repository;
  }

  @Override
  public Optional<GameResultState> find(UUID gameId) {
    // 試合がなければ空を返す（ResultController が 404 にする）
    return repository.findById(gameId).map(RepositoryGameResultSource::toResultState);
  }

  /** 保存済みの試合1件を結果画面用のスナップショットに変換する。 */
  static GameResultState toResultState(GameState game) {
    // 結果を見られるのは、保存された人間参加者本人だけ。CPU は loginName が null なので除く
    Set<String> allowedUsernames = game.players().stream()
        .map(PlayerState::loginName)
        .filter(Objects::nonNull)
        .collect(Collectors.toSet());
    List<ParticipantResult> players = game.players().stream()
        .map(RepositoryGameResultSource::toParticipant)
        .toList();
    return new GameResultState(game.gameId(), toResultStatus(game.status()), allowedUsernames, players);
  }

  /**
   * 2つの GameStatus は値が同じでも別の型なので、名前で対応させる。
   * どちらかに値が追加されて対応しなくなった場合は、valueOf が IllegalArgumentException を投げて気付ける。
   */
  static GameStatus toResultStatus(MovementService.GameStatus status) {
    return GameStatus.valueOf(status.name());
  }

  private static ParticipantResult toParticipant(PlayerState p) {
    // lastAssessmentMonth は最後に判定した月で、StudentStatus の lastAssessmentNumber に当たる
    StudentStatus status = new StudentStatus(p.credits(), p.repeatYears(), p.enrollmentStatus(),
        p.graduationRank(), p.lastAssessmentMonth());
    return new ParticipantResult(p.participantId(), p.playerNumber(), p.displayName(), p.cpu(),
        status, p.worst());
  }
}
