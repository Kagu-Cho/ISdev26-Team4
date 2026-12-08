package oit.is.team7.isdev26team4.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.provisioning.UserDetailsManager;

/**
 * ローカル環境で、別々のユーザーとしてルーム画面を確認するためのアカウント設定です。
 *
 * <p>
 * {@code isdev26team4} ディレクトリで次のコマンドを実行すると、
 * {@code local-demo} Profile を有効にしてアプリを起動できます。
 * 
 * <pre>{@code ./gradlew bootRun --args='--spring.profiles.active=local-demo'}</pre>
 * <p>
 * Windows のコマンドプロンプトまたは PowerShell では、次のコマンドを実行してください。
 * 
 * <pre>{@code gradlew.bat bootRun --args="--spring.profiles.active=local-demo"}</pre>
 * 
 * デモ用認証情報とブラウザーでの確認手順は {@code docs/local-demo-login.md} を参照してください。
 */
@Configuration(proxyBeanMethods = false)
@Profile("local-demo")
public class LocalDemoSecurityConfiguration {

  @Bean
  UserDetailsManager localDemoUsers() {
    UserDetails owner = User.withUsername("demo-owner")
        .password("{noop}owner-demo-2026")
        .roles("USER")
        .build();
    UserDetails player = User.withUsername("demo-player")
        .password("{noop}player-demo-2026")
        .roles("USER")
        .build();
    return new InMemoryUserDetailsManager(owner, player);
  }
}
