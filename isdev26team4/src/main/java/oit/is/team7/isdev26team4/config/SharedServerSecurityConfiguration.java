package oit.is.team7.isdev26team4.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.provisioning.UserDetailsManager;

/**
 * 共有サーバーでの動作確認・発表に使う4人分の固定アカウントです。
 *
 * <p>
 * リポジトリが Public のため、パスワードは BCrypt のハッシュだけを置き、平文はチーム内で共有します。
 * {@code local-demo} Profile ではデモ用アカウント（{@link LocalDemoSecurityConfiguration}）を使うため、
 * ユーザー管理の Bean が重複しないようにこの設定は無効にします。
 */
@Configuration(proxyBeanMethods = false)
@Profile("!local-demo")
public class SharedServerSecurityConfiguration {

  @Bean
  UserDetailsManager sharedServerUsers() {
    return new InMemoryUserDetailsManager(
        user("A", "$2a$10$jId8D8bndHJfUh5qefwfVeyrXWjkAEC1z80iXDsYB8TDycCIsWQ1y"),
        user("B", "$2a$10$X6mZeWLZf3APUjpsG03yaOcUvSSHIX0sZ9nuK5YNA8u2hUd6/1BZK"),
        user("C", "$2a$10$vkRkmnP2Fb9Fcr7.6B4wtOcSoTZ.Nui7GYL7pJ7Qt7DNnRogJTg9G"),
        user("D", "$2a$10$Cxq9VcDfjwjfvtaoXuaZO.HlHBbH06ogZZQ8OHpfFS659HKxBYmbG"));
  }

  private static UserDetails user(String username, String bcryptHash) {
    return User.withUsername(username)
        .password("{bcrypt}" + bcryptHash)
        .roles("USER")
        .build();
  }
}
