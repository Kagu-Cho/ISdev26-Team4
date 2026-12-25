package oit.is.team7.isdev26team4.room;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;

import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import static org.mockito.Mockito.clearInvocations;
import oit.is.team7.isdev26team4.event.SseEventHub;

@WebMvcTest(RoomQueryController.class)
@AutoConfigureMockMvc(addFilters = false)
class RoomQueryControllerTest {

  @Autowired
  private MockMvc mockMvc;

  @MockitoBean
  private RoomRepository repository;

  @MockitoBean
  private GameStartService gameStartService;

  @MockitoBean
  private SseEventHub sseEventHub;

  @BeforeEach
  void beforeGameStart() {
    when(gameStartService.startView(anyInt(), nullable(String.class)))
        .thenReturn(new GameStartService.StartView(false, false, 0, null));
  }

  @Test
  void lobbyOpensSseForLoggedInUsersOnlyBeforeGameStart() throws Exception {
    mockMvc.perform(get("/Enter/12").principal(() -> "bob"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("new EventSource('/Enter/'")))
        .andExpect(content().string(containsString("data-known-participants=\"0\"")))
        .andExpect(content().string(containsString("data-known-started=\"false\"")))
        .andExpect(content().string(containsString("knownParticipants=")))
        .andExpect(content().string(containsString("knownStarted=")))
        .andExpect(content().string(not(containsString("http-equiv=\"refresh\""))));

    mockMvc.perform(get("/Enter/12"))
        .andExpect(status().isOk())
        .andExpect(content().string(not(containsString("new EventSource"))));

    when(gameStartService.startView(12, "owner"))
        .thenReturn(new GameStartService.StartView(true, false, 0, null));
    mockMvc.perform(get("/Enter/12").principal(() -> "owner"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("ゲーム開始")))
        .andExpect(content().string(containsString("new EventSource")));

    when(repository.findRoomNumberByParticipant("bob")).thenReturn("12");
    mockMvc.perform(get("/Enter/12").principal(() -> "bob"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("new EventSource")));

    when(gameStartService.startView(12, "bob"))
        .thenReturn(new GameStartService.StartView(false, true, 1, "game-12"));
    mockMvc.perform(get("/Enter/12").principal(() -> "bob"))
        .andExpect(status().isOk())
        .andExpect(content().string(not(containsString("new EventSource"))))
        .andExpect(content().string(containsString("/games/game-12")));
  }

  @Test
  void roomEventsCatchUpOnParticipantOrStartChangeAndRequireLogin() throws Exception {
    when(repository.countParticipants("12")).thenReturn(2);
    when(sseEventHub.subscribe(anyString())).thenReturn(new SseEmitter());
    mockMvc.perform(get("/Enter/12/events").principal(() -> "bob")
        .param("knownParticipants", "1").param("knownStarted", "false"))
        .andExpect(status().isOk())
        .andExpect(request().asyncStarted());
    verify(sseEventHub).publishUpdate("room:12");

    clearInvocations(sseEventHub);
    when(gameStartService.startView(12, "bob"))
        .thenReturn(new GameStartService.StartView(false, true, 1, "game-12"));
    mockMvc.perform(get("/Enter/12/events").principal(() -> "bob")
        .param("knownParticipants", "2").param("knownStarted", "false"))
        .andExpect(status().isOk())
        .andExpect(request().asyncStarted());
    verify(sseEventHub).publishUpdate("room:12");

    mockMvc.perform(get("/Enter/12/events").param("knownParticipants", "2"))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void startingGamePublishesRoomUpdate() throws Exception {
    when(gameStartService.start(12, "bob", 0)).thenReturn("game-12");
    mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
        .post("/Enter/12/start").principal(() -> "bob").param("version", "0"))
        .andExpect(status().is3xxRedirection());
    verify(sseEventHub).publishUpdate("room:12");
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
