package io.github.rianemilio.dispatch.auth;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class RegistrationService {

  private final TransactionTemplate tx;
  private final AccountRepository accounts;
  private final PasswordEncoder passwords;

  RegistrationService(
      TransactionTemplate tx, AccountRepository accounts, PasswordEncoder passwords) {
    this.tx = tx;
    this.accounts = accounts;
    this.passwords = passwords;
  }

  /** Creates the user, its roles and one profile per role. False when the e-mail is taken. */
  public boolean register(RegisterRequest request) {
    // BCrypt is slow on purpose: hash before the transaction, not while holding a connection.
    String hash = Objects.requireNonNull(passwords.encode(request.password()));
    return Objects.requireNonNull(tx.execute(status -> createAccount(request, hash)));
  }

  private boolean createAccount(RegisterRequest request, String hash) {
    var inserted = accounts.insertIfAbsent(request.email(), hash);
    if (inserted.isEmpty()) {
      return false;
    }
    UUID userId = inserted.get();
    Set<String> roles = request.roles();
    roles.forEach(role -> accounts.grantRole(userId, role));
    if (roles.contains("client")) {
      accounts.createClientProfile(userId, request.displayName());
    }
    if (roles.contains("professional")) {
      accounts.createProfessionalProfile(userId, request.displayName());
    }
    return true;
  }
}
