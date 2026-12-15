package oit.is.team7.isdev26team4;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@AutoConfigureTestDatabase
@ActiveProfiles("local-demo")
@WithMockUser("demo-player")
class TopPageTest {

  @Autowired
  private MockMvc mockMvc;

  @Autowired
  private JdbcTemplate jdbcTemplate;

  @BeforeEach
  void clearRoomParticipants() {
    jdbcTemplate.update("DELETE FROM room_participant");
  }

  @Test
  void topPageShowsRulesAndLobbyLink() throws Exception {
    // MockMvc は静的ページへのフォワードを自動で追わない。
    mockMvc.perform(get("/"))
        .andExpect(status().isOk())
        .andExpect(forwardedUrl("index.html"));

    String html = mockMvc.perform(get("/index.html"))
        .andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    assertThat(html, containsString("<h1>大学すごろく</h1>"));
    assertThat(html, containsString("4年間で124単位以上"));
    assertThat(html, containsString("卒業順位"));
    assertThat(html, containsString("行動を1つ選ぶ"));
    assertThat(html, containsString("サイコロ"));
    assertThat(html, containsString("<a href=\"/Enter\">ロビーへ進む</a>"));
    assertThat(html, not(containsString("Spring Bootのトップページが表示されています")));
  }

  @Test
  void lobbyShowsVacanciesAndJoinButton() throws Exception {
    mockMvc.perform(get("/Enter"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("空席:")))
        .andExpect(content().string(containsString("参加する")));
  }
}
