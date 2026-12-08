package oit.is.team7.isdev26team4.room;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import java.security.Principal;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import oit.is.team7.isdev26team4.game.GameRepository;

@SpringBootTest
@AutoConfigureMockMvc(addFilters = false)
@AutoConfigureTestDatabase
class GameStartServiceTest {

  private static final String ROOM_NUMBER = "70";

  @Autowired
  private MockMvc mockMvc;

  @Autowired
  private JdbcTemplate jdbcTemplate;

  @Autowired
  private RoomRepository repository;

  @Autowired
  private GameRepository gameRepository;

  @BeforeEach
  void clearRoomState() {
    jdbcTemplate.update("DELETE FROM room_game");
    jdbcTemplate.update("DELETE FROM room_gate");
    jdbcTemplate.update("DELETE FROM room_participant");
    jdbcTemplate.update("DELETE FROM game");
  }

  @ParameterizedTest
  @ValueSource(ints = { 1, 2, 3, 4 })
  void authorizedCreatorStartsAndCpuFillsRemainingSeats(int humanCount) throws Exception {
    List<String> humans = addHumans(humanCount);

    var startResult = mockMvc.perform(post("/Enter/" + ROOM_NUMBER + "/start")
        .principal(principal(humans.getFirst()))
        .param("version", "0"))
        .andExpect(status().is3xxRedirection())
        .andReturn();

    assertEquals(4, repository.countParticipants(ROOM_NUMBER));
    assertEquals(4 - humanCount, countCpuParticipants());
    RoomRepository.RoomGame roomGame = repository.findRoomGame(ROOM_NUMBER);
    assertEquals("/games/" + roomGame.gameId(), startResult.getResponse().getRedirectedUrl());
    GameRepository.GameState game = gameRepository.findById(java.util.UUID.fromString(roomGame.gameId()))
        .orElseThrow();
    assertEquals("PLAYING", game.status().name());
    assertEquals(1, game.version());
    assertEquals(4, game.players().size());
    assertEquals(4 - humanCount, game.players().stream().filter(GameRepository.PlayerState::cpu).count());
    mockMvc.perform(get("/games/" + roomGame.gameId()).principal(principal(humans.getFirst())))
        .andExpect(status().isOk())
        .andExpect(view().name("game"));

    List<RoomRepository.RoomParticipant> ordered = repository.findParticipants(ROOM_NUMBER);
    for (int index = 0; index < humanCount; index++) {
      assertEquals(humans.get(index), ordered.get(index).participantId());
      assertTrue(!ordered.get(index).cpu());
    }
    for (int index = humanCount; index < 4; index++) {
      assertTrue(ordered.get(index).cpu());
      assertNotEquals(humans.getFirst(), ordered.get(index).participantId());
    }
  }

  @Test
  void nonCreatorCannotStartOrCreateGameOrCpuParticipants() throws Exception {
    addHumans(2);

    mockMvc.perform(post("/Enter/" + ROOM_NUMBER + "/start")
        .principal(principal("human-2"))
        .param("version", "0"))
        .andExpect(status().isForbidden());

    assertEquals(2, repository.countParticipants(ROOM_NUMBER));
    assertEquals(0, countCpuParticipants());
    assertEquals(0, jdbcTemplate.queryForObject(
        "SELECT COUNT(*) FROM room_game WHERE room_number = ?", Integer.class, ROOM_NUMBER));
    assertEquals(0, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM game", Integer.class));
  }

  @Test
  void repeatedStartDoesNotDuplicateGameOrParticipants() throws Exception {
    addHumans(2);

    mockMvc.perform(post("/Enter/" + ROOM_NUMBER + "/start")
        .principal(principal("human-1"))
        .param("version", "0"))
        .andExpect(status().is3xxRedirection());
    String gameId = repository.findRoomGame(ROOM_NUMBER).gameId();

    mockMvc.perform(post("/Enter/" + ROOM_NUMBER + "/start")
        .principal(principal("human-1"))
        .param("version", "1"))
        .andExpect(status().isConflict());

    assertEquals(4, repository.countParticipants(ROOM_NUMBER));
    assertEquals(1, jdbcTemplate.queryForObject(
        "SELECT COUNT(*) FROM room_game WHERE room_number = ?", Integer.class, ROOM_NUMBER));
    assertEquals(gameId, repository.findRoomGame(ROOM_NUMBER).gameId());
    assertEquals(1, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM game", Integer.class));
  }

  @Test
  void emptyRoomCannotStart() throws Exception {
    mockMvc.perform(post("/Enter/" + ROOM_NUMBER + "/start")
        .principal(principal("human-1"))
        .param("version", "0"))
        .andExpect(status().isConflict());

    assertEquals(0, repository.countParticipants(ROOM_NUMBER));
    assertEquals(0, jdbcTemplate.queryForObject(
        "SELECT COUNT(*) FROM room_game WHERE room_number = ?", Integer.class, ROOM_NUMBER));
    assertEquals(0, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM game", Integer.class));
  }

  @Test
  void onlyCreatorSeesStartButtonWhileWaiting() throws Exception {
    addHumans(2);

    mockMvc.perform(get("/Enter/" + ROOM_NUMBER).principal(principal("human-1")))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("ゲーム開始")));
    mockMvc.perform(get("/Enter/" + ROOM_NUMBER).principal(principal("human-2")))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("ゲーム開始"))));
  }

  @Test
  void startedRoomShowsBoardLinkToOtherHumanParticipants() throws Exception {
    addHumans(2);
    mockMvc.perform(post("/Enter/" + ROOM_NUMBER + "/start")
        .principal(principal("human-1"))
        .param("version", "0"))
        .andExpect(status().is3xxRedirection());
    String gameId = repository.findRoomGame(ROOM_NUMBER).gameId();

    mockMvc.perform(get("/Enter/" + ROOM_NUMBER).principal(principal("human-2")))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("href=\"/games/" + gameId + "\"")));
    mockMvc.perform(get("/games/" + gameId).principal(principal("human-2")))
        .andExpect(status().isOk())
        .andExpect(view().name("game"));
  }

  private List<String> addHumans(int count) {
    List<String> humans = java.util.stream.IntStream.rangeClosed(1, count)
        .mapToObj(index -> "human-" + index)
        .toList();
    for (String human : humans) {
      assertEquals(1, repository.joinIfVacant(ROOM_NUMBER, human, human));
    }
    return humans;
  }

  private int countCpuParticipants() {
    return jdbcTemplate.queryForObject(
        "SELECT COUNT(*) FROM room_participant WHERE room_number = ? AND cpu = TRUE", Integer.class, ROOM_NUMBER);
  }

  private Principal principal(String name) {
    return () -> name;
  }
}
