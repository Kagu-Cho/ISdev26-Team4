package oit.is.team7.isdev26team4.config;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * 共有サーバー用アカウント（Issue #40）の認証を確認する。
 * 平文パスワードはテストにだけ置く。4桁の数字はハッシュから容易に復元できるため、公開による追加の危険は小さいと判断した。
 */
class SharedServerSecurityConfigurationTest {

  @Nested
  @SpringBootTest
  @AutoConfigureMockMvc
  @ActiveProfiles("default")
  class DefaultProfile {

    @Autowired
    private MockMvc mockMvc;

    @ParameterizedTest
    @CsvSource({ "A, 1111", "B, 2222", "C, 3333", "D, 4444" })
    void sharedUserCanLogInWithCorrectPassword(String username, String password) throws Exception {
      mockMvc.perform(formLogin().user(username).password(password))
          .andExpect(authenticated().withUsername(username).withRoles("USER"));
    }

    @ParameterizedTest
    @CsvSource({ "A, 2222", "B, 1111", "C, 0000", "D, ''" })
    void sharedUserCannotLogInWithWrongPassword(String username, String password) throws Exception {
      mockMvc.perform(formLogin().user(username).password(password))
          .andExpect(unauthenticated())
          .andExpect(redirectedUrl("/login?error"));
    }

    @Test
    void unknownUserCannotLogIn() throws Exception {
      mockMvc.perform(formLogin().user("E").password("5555"))
          .andExpect(unauthenticated())
          .andExpect(redirectedUrl("/login?error"));
    }

    // InMemoryUserDetailsManager はユーザー名の大文字・小文字を区別しない。
    // 小文字で入力しても登録名の "A" でログインされるため、試合の参加者照合（loginName）がずれないことを確認する。
    @Test
    void lowercaseUsernameLogsInAsRegisteredName() throws Exception {
      mockMvc.perform(formLogin().user("a").password("1111"))
          .andExpect(authenticated().withUsername("A"));
    }
  }

  @Nested
  @SpringBootTest
  @AutoConfigureMockMvc
  @ActiveProfiles("local-demo")
  class LocalDemoProfile {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void demoUserStillLogsInWithoutBeanConflict() throws Exception {
      mockMvc.perform(formLogin().user("demo-owner").password("owner-demo-2026"))
          .andExpect(authenticated().withUsername("demo-owner"));
    }

    @ParameterizedTest
    @CsvSource({ "A, 1111", "B, 2222", "C, 3333", "D, 4444" })
    void sharedUserCannotLogInUnderLocalDemo(String username, String password) throws Exception {
      mockMvc.perform(formLogin().user(username).password(password))
          .andExpect(unauthenticated());
    }
  }
}
