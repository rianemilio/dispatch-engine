package io.github.rianemilio.dispatch.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

class LoginServiceTest {

  private final AccountRepository accounts = mock(AccountRepository.class);
  private final PasswordEncoder passwords = mock(PasswordEncoder.class);

  /** Timing is too noisy to assert on, so this checks the work that makes it equal. */
  @Test
  void unknownEmail_stillChecksAPassword() {
    when(passwords.encode(any())).thenReturn("hash of nobody");
    when(accounts.findCredentials("nobody@test.dev")).thenReturn(Optional.empty());
    var login = new LoginService(accounts, passwords, mock(AccessTokenService.class));

    assertThat(login.login("nobody@test.dev", "a password")).isEmpty();

    verify(passwords).matches(eq("a password"), eq("hash of nobody"));
  }
}
