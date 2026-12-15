package oit.is.team7.isdev26team4;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import java.security.Principal;
import java.util.List;
import java.util.UUID;
import java.util.random.RandomGenerator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import oit.is.team7.isdev26team4.event.MonthlyActionService;
import oit.is.team7.isdev26team4.exam.SemesterExamService;
import oit.is.team7.isdev26team4.game.BoardSquareRepository;
import oit.is.team7.isdev26team4.game.GameRepository;
import oit.is.team7.isdev26team4.game.GameRepository.GameState;
import oit.is.team7.isdev26team4.game.GameRepository.PlayerState;
import oit.is.team7.isdev26team4.game.MovementService;
import oit.is.team7.isdev26team4.game.MovementService.GameStatus;
import oit.is.team7.isdev26team4.game.TurnService;
import oit.is.team7.isdev26team4.result.GraduationService;
import oit.is.team7.isdev26team4.result.ResultController.ResultRow;
import oit.is.team7.isdev26team4.room.RoomRepository;

@SpringBootTest
@AutoConfigureMockMvc(addFilters = false)
@AutoConfigureTestDatabase
class FullGamePlayTest {

  private static final int MAX_TURN_SUBMISSIONS = 200;

  @Autowired
  private MockMvc mockMvc;

  @Autowired
  private RoomRepository roomRepository;

  @Autowired
  private GameRepository gameRepository;

  @Test
  @DisplayName("AC1〜AC3: 2人で参加してCPU補充から結果表示まで完走し、固定乱数で再現する")
  void twoHumanPlayersCanFinishTheGameAndViewPersistedResults() throws Exception {
    String runId = UUID.randomUUID().toString().substring(0, 8);
    GameOutcome first = playGame("first-" + runId);
    GameOutcome second = playGame("second-" + runId);

    assertEquals(first.finishedMonth(), second.finishedMonth(), "固定乱数なら終了月が一致する");
    assertEquals(first.ranksByPlayerNumber(), second.ranksByPlayerNumber(), "固定乱数なら順位が一致する");
    assertResults(first);
    assertResults(second);
  }

  private GameOutcome playGame(String suffix) throws Exception {
    String roomNumber = Integer.toString(10000 + Math.floorMod(UUID.randomUUID().hashCode(), 1000000));
    String firstHuman = "alice-" + suffix;
    String secondHuman = "bob-" + suffix;

    mockMvc.perform(get("/Enter/" + roomNumber).principal(principal(firstHuman)))
        .andExpect(status().isOk());
    mockMvc.perform(post("/Enter/" + roomNumber + "/participants").principal(principal(firstHuman)))
        .andExpect(status().is3xxRedirection())
        .andExpect(redirectedUrl("/Enter/" + roomNumber));
    mockMvc.perform(post("/Enter/" + roomNumber + "/participants").principal(principal(secondHuman)))
        .andExpect(status().is3xxRedirection());

    mockMvc.perform(get("/Enter/" + roomNumber).principal(principal(firstHuman)))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("ゲーム開始")));
    mockMvc.perform(post("/Enter/" + roomNumber + "/start")
        .principal(principal(firstHuman))
        .param("version", "0"))
        .andExpect(status().is3xxRedirection());

    RoomRepository.RoomGame roomGame = roomRepository.findRoomGame(roomNumber);
    assertTrue(roomGame != null, "開始後はルームと試合が紐付く");
    UUID gameId = UUID.fromString(roomGame.gameId());
    GameState started = gameRepository.findById(gameId).orElseThrow();
    assertEquals(GameStatus.PLAYING, started.status());
    assertEquals(4, started.players().size());
    assertEquals(2, started.players().stream().filter(PlayerState::cpu).count());
    assertEquals(4, roomRepository.countParticipants(roomNumber));

    int submissions = 0;
    GameState state = started;
    while (state.status() != GameStatus.FINISHED) {
      assertTrue(submissions < MAX_TURN_SUBMISSIONS,
          "終了までの人間の手番送信が上限を超えた: month=" + state.month());

      GameState currentState = state;
      PlayerState activePlayer = currentState.players().stream()
          .filter(player -> player.playerNumber() == currentState.currentPlayerNumber())
          .findFirst()
          .orElseThrow();
      assertFalse(activePlayer.cpu(), "人間の手番に到達するまでCPU手番が自動実行される");
      String loginName = activePlayer.loginName();

      mockMvc.perform(get("/games/" + gameId).principal(principal(loginName)))
          .andExpect(status().isOk())
          .andExpect(view().name("game"));
      mockMvc.perform(post("/games/" + gameId + "/turns")
          .principal(principal(loginName))
          .param("action", "STUDY")
          .param("requestId", UUID.randomUUID().toString())
          .param("version", Long.toString(state.version())))
          .andExpect(status().is3xxRedirection());

      submissions++;
      state = gameRepository.findById(gameId).orElseThrow();
    }

    List<Integer> ranksByPlayerNumber = state.players().stream()
        .map(PlayerState::graduationRank)
        .toList();
    List<Integer> graduatedRanks = state.players().stream()
        .map(PlayerState::graduationRank)
        .filter(rank -> rank > 0)
        .sorted()
        .toList();
    assertEquals(List.of(1, 2, 3), graduatedRanks);
    assertEquals(3, state.players().stream().filter(player -> player.graduationRank() > 0).count());
    PlayerState worst = state.players().stream()
        .filter(player -> player.graduationRank() == 0)
        .findFirst()
        .orElseThrow();
    assertTrue(worst.worst());

    return new GameOutcome(gameId, firstHuman, state.month(), ranksByPlayerNumber, state);
  }

  private void assertResults(GameOutcome outcome) throws Exception {
    UUID gameId = outcome.gameId();
    String firstHuman = outcome.firstHuman();
    GameState state = outcome.gameState();
    PlayerState worst = state.players().stream()
        .filter(PlayerState::worst)
        .findFirst()
        .orElseThrow();

    MvcResult pageResult = mockMvc.perform(get("/games/" + gameId + "/result").principal(principal(firstHuman)))
        .andExpect(status().isOk())
        .andExpect(view().name("result"))
        .andExpect(content().string(containsString(firstHuman)))
        .andExpect(content().string(containsString(worst.displayName())))
        .andExpect(content().string(containsString("4（ワースト）")))
        .andReturn();
    @SuppressWarnings("unchecked")
    List<ResultRow> pageRows = (List<ResultRow>) pageResult.getModelAndView().getModel().get("results");
    for (PlayerState player : state.players()) {
      assertTrue(pageResult.getResponse().getContentAsString().contains(player.displayName()));
      ResultRow row = pageRows.stream()
          .filter(resultRow -> resultRow.playerNumber() == player.playerNumber())
          .findFirst()
          .orElseThrow();
      assertEquals(player.displayName(), row.displayName());
      assertEquals(player.credits(), row.credits());
      assertEquals(player.repeatYears(), row.repeatYears());
      assertEquals(player.graduationRank(), row.graduationRank());
      assertEquals(player.worst(), row.worst());
    }

    MvcResult apiResult = mockMvc.perform(get("/api/games/" + gameId + "/result")
        .principal(principal(firstHuman)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("FINISHED"))
        .andExpect(jsonPath("$.players", hasSize(4)))
        .andReturn();

    for (PlayerState player : state.players()) {
      int resultIndex = player.worst() ? 3 : player.graduationRank() - 1;
      String row = "$.players[" + resultIndex + "]";
      mockMvc.perform(get("/api/games/" + gameId + "/result")
          .principal(principal(firstHuman)))
          .andExpect(status().isOk())
          .andExpect(jsonPath(row + ".displayName").value(player.displayName()))
          .andExpect(jsonPath(row + ".credits").value(player.credits()))
          .andExpect(jsonPath(row + ".repeatYears").value(player.repeatYears()))
          .andExpect(jsonPath(row + ".graduationRank").value(player.graduationRank()))
          .andExpect(jsonPath(row + ".worst").value(player.worst()));
    }
    assertTrue(apiResult.getResponse().getContentAsString().contains("\"worst\":true"));

  }

  private static Principal principal(String name) {
    return () -> name;
  }

  private record GameOutcome(
      UUID gameId, String firstHuman, int finishedMonth, List<Integer> ranksByPlayerNumber, GameState gameState) {
  }

  @TestConfiguration(proxyBeanMethods = false)
  static class FixedRandomConfiguration {

    @Bean
    @Primary
    MovementService fixedMovementService(BoardSquareRepository boardSquareRepository) {
      return new MovementService(new FixedDiceRandom(), boardSquareRepository);
    }

    @Bean
    @Primary
    SemesterExamService fixedSemesterExamService() {
      return new SemesterExamService(new FixedExamRandom());
    }

    @Bean
    @Primary
    TurnService fixedTurnService(
        GameRepository gameRepository,
        MovementService movementService,
        MonthlyActionService monthlyActionService,
        SemesterExamService semesterExamService,
        GraduationService graduationService) {
      return new TurnService(gameRepository, movementService, monthlyActionService,
          semesterExamService, graduationService, new FixedActionRandom());
    }
  }

  private static final class FixedDiceRandom implements RandomGenerator {
    @Override
    public long nextLong() {
      return 0;
    }

    @Override
    public int nextInt(int origin, int bound) {
      return bound - 1;
    }
  }

  private static final class FixedActionRandom implements RandomGenerator {
    @Override
    public long nextLong() {
      return 0;
    }

    @Override
    public int nextInt(int bound) {
      return 0;
    }

    @Override
    public double nextDouble() {
      return 0.0;
    }
  }

  private static final class FixedExamRandom implements RandomGenerator {
    private long drawCount;

    @Override
    public long nextLong() {
      return 0;
    }

    @Override
    public double nextDouble() {
      int positionInSemester = (int) (drawCount++ % 64);
      return positionInSemester >= 56 ? 0.99 : 0.0;
    }
  }
}
