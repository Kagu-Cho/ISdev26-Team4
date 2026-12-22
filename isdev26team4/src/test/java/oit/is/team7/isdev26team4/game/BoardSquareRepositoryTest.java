package oit.is.team7.isdev26team4.game;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import oit.is.team7.isdev26team4.game.MovementService.GameStatus;
import oit.is.team7.isdev26team4.game.MovementService.GameTurnState;
import oit.is.team7.isdev26team4.game.MovementService.LandingEventType;
import oit.is.team7.isdev26team4.game.MovementService.PlayerMoveState;
import oit.is.team7.isdev26team4.result.GraduationService.EnrollmentStatus;

@SpringBootTest
@AutoConfigureTestDatabase
@AutoConfigureMockMvc(addFilters = false)
class BoardSquareRepositoryTest {

  @Autowired
  private BoardSquareRepository repository;

  @Autowired
  private JdbcTemplate jdbc;

  @Autowired
  private MockMvc mockMvc;

  @Test
  void schemaSeedIsReadForTheGameBoardAndMovementService() throws Exception {
    List<BoardSquare> squares = repository.findAll();
    assertEquals(BoardSquareTestFixtures.defaultSquares(), squares);

    mockMvc.perform(get("/game"))
        .andExpect(status().isOk())
        .andExpect(model().attribute("squares", hasSize(100)));

    MovementService service = new MovementService(repository);
    MovementService.MoveOutcome outcome = service.moveAndAdvanceTurn(
        onePlayerAt(7), 1, 3);
    assertEquals(10, outcome.movedTo());
    assertEquals(LandingEventType.EVENT, outcome.landingEventType());
  }

  @Test
  @Transactional
  void movementUsesSquareTypesLoadedFromTheDatabase() {
    jdbc.update("UPDATE board_square SET name = ?, type = ? WHERE id = 10", "特別講義", BoardSquare.TYPE_STUDY);
    jdbc.update("UPDATE board_square SET name = ?, type = ? WHERE id = 12", "臨時大学祭", BoardSquare.TYPE_EVENT);

    MovementService service = new MovementService(repository);

    MovementService.MoveOutcome atTen = service.moveAndAdvanceTurn(onePlayerAt(7), 1, 3);
    assertEquals(10, atTen.movedTo());
    assertEquals(LandingEventType.NONE, atTen.landingEventType());

    MovementService.MoveOutcome atTwelve = service.moveAndAdvanceTurn(onePlayerAt(7), 1, 5);
    assertEquals(12, atTwelve.movedTo());
    assertEquals(LandingEventType.EVENT, atTwelve.landingEventType());
  }

  private static GameTurnState onePlayerAt(int squareId) {
    return new GameTurnState(
        GameStatus.PLAYING,
        3,
        1,
        List.of(new PlayerMoveState(1, squareId, EnrollmentStatus.ENROLLED, false, 0)));
  }
}
