package oit.is.team7.isdev26team4.config;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.beans.factory.annotation.Autowired;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("default")
class LocalDemoSecurityDisabledByDefaultTest {

  @Autowired
  private MockMvc mockMvc;

  @Test
  void demoCredentialsCannotAuthenticateWithoutLocalDemoProfile() throws Exception {
    mockMvc.perform(formLogin().user("demo-owner").password("owner-demo-2026"))
        .andExpect(unauthenticated());
    mockMvc.perform(formLogin().user("demo-player").password("player-demo-2026"))
        .andExpect(unauthenticated());
  }
}
