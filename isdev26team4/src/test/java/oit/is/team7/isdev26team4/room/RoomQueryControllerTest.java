package oit.is.team7.isdev26team4.room;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(RoomQueryController.class)
@AutoConfigureMockMvc(addFilters = false)
class RoomQueryControllerTest {

  @Autowired
  private MockMvc mockMvc;

  @MockitoBean
  private RoomRepository repository;

  @MockitoBean
  private GameStartService gameStartService;

  @BeforeEach
  void beforeGameStart() {
    when(gameStartService.startView(anyInt(), nullable(String.class)))
        .thenReturn(new GameStartService.StartView(false, false, 0, null));
  }

  @Test
  void lobbyRefreshesOnlyAfterJoiningAndBeforeGameStart() throws Exception {
    mockMvc.perform(get("/Enter/12").principal(() -> "bob"))
        .andExpect(status().isOk())
        .andExpect(content().string(not(containsString("http-equiv=\"refresh\""))));

    when(repository.findRoomNumberByParticipant("bob")).thenReturn("12");
    mockMvc.perform(get("/Enter/12").principal(() -> "bob"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("http-equiv=\"refresh\" content=\"5\"")));

    when(gameStartService.startView(12, "bob"))
        .thenReturn(new GameStartService.StartView(false, true, 1, "game-12"));
    mockMvc.perform(get("/Enter/12").principal(() -> "bob"))
        .andExpect(status().isOk())
        .andExpect(content().string(not(containsString("http-equiv=\"refresh\""))))
        .andExpect(content().string(containsString("/games/game-12")));
  }

  @Test
  void enterShowsRoomNameAndAvailableSeats() throws Exception {
    mockMvc.perform(get("/Enter/12"))
        .andExpect(status().isOk())
        .andExpect(view().name("room"))
        .andExpect(content().string(containsString("Room(12)")))
        .andExpect(content().string(containsString("参加人数: <span>0</span>人")))
        .andExpect(content().string(containsString("空席: <span>4</span>席")));
  }

  @Test
  void refreshKeepsParticipantCountAndVacancyConsistent() throws Exception {
    String firstResponse = mockMvc.perform(get("/Enter/12"))
        .andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    String refreshedResponse = mockMvc.perform(get("/Enter/12"))
        .andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();

    org.junit.jupiter.api.Assertions.assertEquals(firstResponse, refreshedResponse);
  }

  @Test
  void enterWithoutRoomNumberUsesTheDefaultRoom() throws Exception {
    mockMvc.perform(get("/Enter"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Room(1)")));
  }

  @Test
  void nonNumericRoomNumberIsRejected() throws Exception {
    mockMvc.perform(get("/Enter/not-a-number"))
        .andExpect(status().isBadRequest());
  }
}
