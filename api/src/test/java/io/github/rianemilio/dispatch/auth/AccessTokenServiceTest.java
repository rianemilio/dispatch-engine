package io.github.rianemilio.dispatch.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

class AccessTokenServiceTest {

  private static final Duration TTL = Duration.ofMinutes(15);

  private final JwtProperties properties = new JwtProperties("s".repeat(32), TTL);
  private final JwtConfig config = new JwtConfig();
  private final AccessTokenService tokens =
      new AccessTokenService(config.jwtEncoder(properties), properties);

  @Test
  void issuedToken_carriesUserRolesAndDeadline() {
    UUID user = UUID.randomUUID();

    String token = tokens.issue(user, List.of("client", "professional"));

    Jwt jwt = config.jwtDecoder(properties).decode(token);
    assertThat(jwt.getSubject()).isEqualTo(user.toString());
    assertThat(jwt.getClaimAsStringList("roles")).containsExactly("client", "professional");
    assertThat(jwt.getHeaders()).containsEntry("alg", "HS256");
    Instant issuedAt = Objects.requireNonNull(jwt.getIssuedAt());
    assertThat(jwt.getExpiresAt()).isEqualTo(issuedAt.plus(TTL));
  }
}
