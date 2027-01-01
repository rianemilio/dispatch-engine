package io.github.rianemilio.dispatch.auth;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class AccountRepository {

  public record Credentials(UUID userId, String passwordHash) {}

  private final JdbcClient jdbc;

  AccountRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /** Empty when the e-mail is taken, in any letter case. */
  public Optional<UUID> insertIfAbsent(String email, String passwordHash) {
    return jdbc.sql(
            """
            INSERT INTO users (email, password_hash)
            VALUES (:email, :hash)
            ON CONFLICT (lower(email)) DO NOTHING
            RETURNING id
            """)
        .param("email", email)
        .param("hash", passwordHash)
        .query(UUID.class)
        .optional();
  }

  public void grantRole(UUID userId, String role) {
    jdbc.sql("INSERT INTO user_roles (user_id, role) VALUES (:user, :role)")
        .param("user", userId)
        .param("role", role)
        .update();
  }

  public void createClientProfile(UUID userId, String displayName) {
    jdbc.sql("INSERT INTO client_profiles (user_id, display_name) VALUES (:user, :name)")
        .param("user", userId)
        .param("name", displayName)
        .update();
  }

  /** Starts offline with the default capacity. */
  public void createProfessionalProfile(UUID userId, String displayName) {
    jdbc.sql("INSERT INTO professional_profiles (user_id, display_name) VALUES (:user, :name)")
        .param("user", userId)
        .param("name", displayName)
        .update();
  }

  public Optional<Credentials> findCredentials(String email) {
    return jdbc.sql("SELECT id, password_hash FROM users WHERE lower(email) = lower(:email)")
        .param("email", email)
        .query((rs, row) ->
            new Credentials(rs.getObject("id", UUID.class), rs.getString("password_hash")))
        .optional();
  }

  public List<String> rolesOf(UUID userId) {
    return jdbc.sql("SELECT role FROM user_roles WHERE user_id = :user ORDER BY role")
        .param("user", userId)
        .query((rs, row) -> rs.getString("role"))
        .list();
  }
}
