package oit.is.team7.isdev26team4.result;

import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import oit.is.team7.isdev26team4.game.GameRepository;
import oit.is.team7.isdev26team4.game.GameRepository.GameState;
import oit.is.team7.isdev26team4.game.GameRepository.PlayerState;
import oit.is.team7.isdev26team4.game.MovementService;
import oit.is.team7.isdev26team4.result.GraduationService.EnrollmentStatus;

/**
 * モックを使わず、実際に H2 へ保存した試合を結果API・結果画面から読めることを確かめる（#11 → #36 → #13）。
 * Bean の組み立てまで含めて確認したいので @SpringBootTest を使う。
 */
@SpringBootTest
@AutoConfigureMockMvc
@AutoConfigureTestDatabase
@DisplayName("Issue #36 保存済み試合から結果API・画面への接続")
class RepositoryGameResultSourceIntegrationTest {
  private final UUID finished = UUID.randomUUID();
  private final UUID playing = UUID.randomUUID();
  @Autowired
  private MockMvc mockMvc;
  @Autowired
  private GameRepository repository;
  @Autowired
  private JdbcTemplate jdbc;
  @Autowired
  private ApplicationContext applicationContext;

  // ID を player 番号から作ると試合間で重複するので、試合ごとにランダムにする
  private static PlayerState player(int number, String login, String name, EnrollmentStatus enrollment,
      int credits, int repeats, int rank, boolean worst) {
    return new PlayerState(UUID.randomUUID(), number, login, name, 100, credits, 50, 0, 10000,
        login == null, false, enrollment, repeats, enrollment == EnrollmentStatus.GRADUATED, 40, rank,
        worst, 36);
  }

  /** 人間2人（alice・bob）と CPU 2人の試合。順位は 1〜3 位が卒業、CPU 2 が未卒業ワースト。 */
  private void save(UUID gameId, MovementService.GameStatus status) {
    List<PlayerState> players = List.of(
        player(1, "alice", "学生A", EnrollmentStatus.GRADUATED, 126, 1, 2, false),
        player(2, null, "CPU 1", EnrollmentStatus.GRADUATED, 128, 0, 1, false),
        player(3, "bob", "学生B", EnrollmentStatus.GRADUATED, 124, 0, 3, false),
        player(4, null, "CPU 2", EnrollmentStatus.REMEDIAL, 98, 2, 0, true));
    repository.insert(new GameState(gameId, status, 48, 1,
        players.stream().map(PlayerState::participantId).toList(), players, 0));
  }

  @BeforeEach
  void saveGames() {
    jdbc.update("DELETE FROM game");
    save(finished, MovementService.GameStatus.FINISHED);
    save(playing, MovementService.GameStatus.PLAYING);
  }

  @Test
  @DisplayName("AC2 通常プロファイルでは GameResultSource が1つだけ登録される")
  void registersExactlyOneGameResultSource() {
    org.junit.jupiter.api.Assertions.assertEquals(
        1, applicationContext.getBeansOfType(ResultController.GameResultSource.class).size());
  }

  @Test
  @DisplayName("AC1 保存済みの順位・単位・留年回数・ワースト・状態をAPIで返す")
  void apiReturnsSavedResult() throws Exception {
    mockMvc.perform(get("/api/games/" + finished + "/result").with(user("alice"))
        .accept(MediaType.APPLICATION_JSON))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.gameId").value(finished.toString()))
        .andExpect(jsonPath("$.status").value("FINISHED"))
        .andExpect(jsonPath("$.players", hasSize(4)))
        .andExpect(jsonPath("$.players[*].displayName").value(contains("CPU 1", "学生A", "学生B", "CPU 2")))
        .andExpect(jsonPath("$.players[1].credits").value(126))
        .andExpect(jsonPath("$.players[1].repeatYears").value(1))
        .andExpect(jsonPath("$.players[1].graduationRank").value(2))
        .andExpect(jsonPath("$.players[3].enrollmentStatus").value("REMEDIAL"))
        .andExpect(jsonPath("$.players[3].resultRank").value(4))
        .andExpect(jsonPath("$.players[3].worst").value(true))
        .andExpect(jsonPath("$.allowedUsernames").doesNotExist());
  }

  @Test
  @DisplayName("AC1 結果画面にも保存済みの結果が表示される")
  void pageShowsSavedResult() throws Exception {
    mockMvc.perform(get("/games/" + finished + "/result").with(user("bob")))
        .andExpect(status().isOk())
        .andExpect(model().attribute("completed", true))
        .andExpect(model().attribute("results", hasSize(4)))
        .andExpect(content().string(containsString("学生A")))
        .andExpect(content().string(containsString("CPU 2")));
  }

  @Test
  @DisplayName("AC2 試合に参加していないユーザーは API・画面とも 403")
  void outsiderIsForbidden() throws Exception {
    mockMvc.perform(get("/api/games/" + finished + "/result").with(user("carol")))
        .andExpect(status().isForbidden());
    mockMvc.perform(get("/games/" + finished + "/result").with(user("carol")))
        .andExpect(status().isForbidden());
  }

  @Test
  @DisplayName("AC2 終了前の試合は参加者でも API・画面とも 409")
  void unfinishedGameIsConflict() throws Exception {
    mockMvc.perform(get("/api/games/" + playing + "/result").with(user("alice")))
        .andExpect(status().isConflict());
    mockMvc.perform(get("/games/" + playing + "/result").with(user("alice")))
        .andExpect(status().isConflict());
  }
}
