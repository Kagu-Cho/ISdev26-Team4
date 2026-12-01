package oit.is.team7.isdev26team4.config;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@AutoConfigureTestDatabase
@ActiveProfiles("local-demo")
class LocalDemoSecurityConfigurationTest {

  @Autowired
  private MockMvc mockMvc;

  @Autowired
  private JdbcTemplate jdbcTemplate;

  @BeforeEach
  void clearParticipants() {
    jdbcTemplate.update("DELETE FROM room_participant");
  }

  @Test
  void twoDemoUsersCanJoinTheSameRoomInSeparateSessions() throws Exception {
    MockHttpSession ownerSession = login("demo-owner", "owner-demo-2026", "demo-owner");
    MockHttpSession playerSession = login("demo-player", "player-demo-2026", "demo-player");

    assertNotSame(ownerSession, playerSession);
    mockMvc.perform(get("/Enter/1").session(ownerSession))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("参加人数: <span>0</span>人")));
    mockMvc.perform(get("/Enter/1").session(playerSession))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("参加人数: <span>0</span>人")));

    mockMvc.perform(post("/Enter/1/participants").session(ownerSession).with(csrf()))
        .andExpect(status().is3xxRedirection())
        .andExpect(redirectedUrl("/Enter/1"));
    mockMvc.perform(post("/Enter/1/participants").session(playerSession).with(csrf()))
        .andExpect(status().is3xxRedirection())
        .andExpect(redirectedUrl("/Enter/1"));

    mockMvc.perform(get("/Enter/1").session(playerSession))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("参加人数: <span>2</span>人")))
        .andExpect(content().string(not(containsString("ゲーム開始"))));
    mockMvc.perform(get("/Enter/1").session(ownerSession))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("参加人数: <span>2</span>人")))
        .andExpect(content().string(containsString("ゲーム開始")));
  }

  private MockHttpSession login(String username, String password, String expectedUsername) throws Exception {
    MvcResult result = mockMvc.perform(formLogin().user(username).password(password))
        .andExpect(authenticated().withUsername(expectedUsername))
        .andReturn();
    MockHttpSession session = (MockHttpSession) result.getRequest().getSession(false);
    assertNotNull(session);
    return session;
  }
}
