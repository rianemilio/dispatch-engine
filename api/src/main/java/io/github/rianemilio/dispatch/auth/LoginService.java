package io.github.rianemilio.dispatch.auth;

import io.github.rianemilio.dispatch.auth.AccountRepository.Credentials;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class LoginService {

  private final AccountRepository accounts;
  private final PasswordEncoder passwords;
  private final AccessTokenService tokens;
  private final String unknownUserHash;

  LoginService(AccountRepository accounts, PasswordEncoder passwords, AccessTokenService tokens) {
    this.accounts = accounts;
    this.passwords = passwords;
    this.tokens = tokens;
    this.unknownUserHash = Objects.requireNonNull(passwords.encode("no user has this password"));
  }

  /** Returns an access token, or empty for a wrong password and for an unknown e-mail alike. */
  public Optional<String> login(String email, String password) {
    var account = accounts.findCredentials(email);
    // An unknown e-mail costs one BCrypt check too: answering faster would reveal who has an
    // account.
    String hash = account.map(Credentials::passwordHash).orElse(unknownUserHash);
    boolean matches = passwords.matches(password, hash);
    if (account.isEmpty() || !matches) {
      return Optional.empty();
    }
    UUID userId = account.get().userId();
    return Optional.of(tokens.issue(userId, accounts.rolesOf(userId)));
  }
}
