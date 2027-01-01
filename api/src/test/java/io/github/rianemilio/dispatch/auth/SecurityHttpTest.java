package io.github.rianemilio.dispatch.auth;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.rianemilio.dispatch.PostgresTestConfig;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;

/**
 * Goes through a real server: MockMvc skips the second dispatch to the error page, which is where a
 * wrong security rule replaces the original status.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(PostgresTestConfig.class)
class SecurityHttpTest {

  private static final String ORDER = "/orders/7f0c8b1e-0000-4000-8000-000000000001";

  @Autowired Environment environment;
  @Autowired AccessTokenService tokens;
  @Autowired JwtEncoder encoder;
  @Autowired JwtProperties properties;

  @Test
  void withoutToken_isUnauthorized() throws Exception {
    HttpResponse<Void> response = send(request("PUT", ORDER));

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(response.headers().firstValue("WWW-Authenticate").orElseThrow())
        .startsWith("Bearer");
    assertThat(response.headers().firstValue("Set-Cookie")).isEmpty();
  }

  @Test
  void expiredToken_isUnauthorized() throws Exception {
    // Well past the 60 s of clock skew that the decoder tolerates.
    Instant expiredAt = Instant.now().minus(Duration.ofMinutes(5));
    JwtClaimsSet claims =
        JwtClaimsSet.builder()
            .subject(UUID.randomUUID().toString())
            .issuedAt(expiredAt.minus(properties.accessTokenTtl()))
            .expiresAt(expiredAt)
            .claim("roles", List.of("client"))
            .build();
    String token = encoder.encode(JwtEncoderParameters.from(claims)).getTokenValue();

    assertThat(statusOf("PUT", ORDER, token)).isEqualTo(401);
  }

  @Test
  void tokenSignedWithAnotherSecret_isUnauthorized() throws Exception {
    var other = new JwtProperties("x".repeat(32), properties.accessTokenTtl());
    var forger = new AccessTokenService(new JwtConfig().jwtEncoder(other), other);
    String token = forger.issue(UUID.randomUUID(), List.of("client"));

    assertThat(statusOf("PUT", ORDER, token)).isEqualTo(401);
  }

  /** 404 means the request got past security: the controllers do not exist yet. */
  @ParameterizedTest
  @CsvSource({
    "PUT,  /orders/1,                     client,       404",
    "PUT,  /orders/1,                     professional, 403",
    "POST, /orders/1/accept,              professional, 404",
    "POST, /orders/1/accept,              client,       403",
    "GET,  /professionals/me/offers,      professional, 404",
    "GET,  /professionals/me/offers,      client,       403",
    "GET,  /not-listed,                   admin,        403",
  })
  void eachRoute_requiresItsRole(String method, String path, String role, int expected)
      throws Exception {
    String token = tokens.issue(UUID.randomUUID(), List.of(role));

    assertThat(statusOf(method, path, token)).isEqualTo(expected);
  }

  private int statusOf(String method, String path, String token) throws Exception {
    return send(request(method, path).header("Authorization", "Bearer " + token)).statusCode();
  }

  private HttpRequest.Builder request(String method, String path) {
    String port = environment.getRequiredProperty("local.server.port");
    return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
        .method(method, BodyPublishers.noBody());
  }

  private static HttpResponse<Void> send(HttpRequest.Builder request)
      throws IOException, InterruptedException {
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(request.build(), BodyHandlers.discarding());
    }
  }
}
