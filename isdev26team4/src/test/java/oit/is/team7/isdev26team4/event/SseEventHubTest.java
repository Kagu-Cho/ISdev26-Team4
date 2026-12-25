package oit.is.team7.isdev26team4.event;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

class SseEventHubTest {

  @Test
  void publishesUpdateEventToAnOpenSubscriber() throws Exception {
    SseEventHub hub = new SseEventHub();
    MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new EventTestController(hub)).build();

    MvcResult pending = mockMvc.perform(get("/events"))
        .andExpect(request().asyncStarted())
        .andReturn();
    hub.publishUpdate("test");

    mockMvc.perform(asyncDispatch(pending))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("event:update")))
        .andExpect(content().string(containsString("data:update")));
  }

  @RestController
  private static class EventTestController {
    private final SseEventHub hub;

    EventTestController(SseEventHub hub) {
      this.hub = hub;
    }

    @GetMapping("/events")
    SseEmitter events() {
      return hub.subscribe("test");
    }
  }
}
