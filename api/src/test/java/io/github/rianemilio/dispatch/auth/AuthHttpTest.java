package io.github.rianemilio.dispatch.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import io.github.rianemilio.dispatch.PostgresTestConfig;
import io.github.rianemilio.dispatch.support.TestData;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(PostgresTestConfig.class)
@ExtendWith(OutputCaptureExtension.class)
class AuthHttpTest {

  private static final String BOTH_ROLES = "\"client\",\"professional\"";

  @Autowired Environment environment;
  @Autowired JdbcClient jdbc;
  @Autowired JwtDecoder decoder;

  @BeforeEach
  void cleanDatabase() {
    new TestData(jdbc).reset();
  }

  @Test
  void registerThenLogin_returnsATokenWithTheGrantedRoles() throws Exception {
    assertThat(register("ana@test.dev", "correct horse", BOTH_ROLES).statusCode()).isEqualTo(201);

    HttpResponse<String> response = login("ANA@test.dev", "correct horse");

    assertThat(response.statusCode()).isEqualTo(200);
    Jwt token = decoder.decode(JsonPath.read(response.body(), "$.accessToken"));
    UUID user = jdbc.sql("SELECT id FROM users").query(UUID.class).single();
    assertThat(token.getSubject()).isEqualTo(user.toString());
    assertThat(token.getClaimAsStringList("roles")).containsExactly("client", "professional");
  }

  @Test
  void takenEmail_isAConflictInAnyLetterCase() throws Exception {
    register("ana@test.dev", "correct horse", "\"client\"");

    HttpResponse<String> again = register("Ana@Test.dev", "another one", "\"professional\"");

    assertThat(again.statusCode()).isEqualTo(409);
    assertThat(login("ana@test.dev", "another one").statusCode()).isEqualTo(401);
    assertThat(users()).isEqualTo(1);
  }

  @ParameterizedTest
  @CsvSource(
      quoteCharacter = '\'',
      value = {
        "ana@test.dev, correct horse, '\"admin\"'",
        "ana@test.dev, correct horse, '\"client\",\"admin\"'",
        "ana@test.dev, correct horse, 'null'",
        "ana@test.dev, correct horse, ''",
        "ana@test.dev, 7-chars,       '\"client\"'",
        "not-an-email, correct horse, '\"client\"'",
      })
  void invalidSignUp_isRefused(String email, String password, String roles) throws Exception {
    assertThat(register(email, password, roles).statusCode()).isEqualTo(400);
    assertThat(users()).isZero();
  }

  /** 'é' takes two bytes: 36 of them fill BCrypt's 72 bytes, 37 go past it. */
  @ParameterizedTest
  @CsvSource({"36, 201", "37, 400"})
  void passwordLimit_countsBytes(int characters, int expected) throws Exception {
    assertThat(register("ana@test.dev", "é".repeat(characters), "\"client\"").statusCode())
        .isEqualTo(expected);
  }

  @Test
  void unknownEmailAndWrongPassword_lookTheSame() throws Exception {
    register("ana@test.dev", "correct horse", "\"client\"");

    HttpResponse<String> wrongPassword = login("ana@test.dev", "wrong horse");
    HttpResponse<String> unknownEmail = login("nobody@test.dev", "correct horse");
    HttpResponse<String> tooLong = login("ana@test.dev", "x".repeat(100));

    assertThat(wrongPassword.statusCode()).isEqualTo(401);
    assertThat(unknownEmail.statusCode()).isEqualTo(401);
    assertThat(tooLong.statusCode()).isEqualTo(401);
    assertThat(unknownEmail.body()).isEqualTo(wrongPassword.body());
  }

  @Test
  void refusedPassword_isNotLogged(CapturedOutput output) throws Exception {
    assertThat(register("ana@test.dev", "s3cr3t!", "\"client\"").statusCode()).isEqualTo(400);

    assertThat(output).doesNotContain("s3cr3t!");
  }

  private int users() {
    return jdbc.sql("SELECT count(*) FROM users").query(Integer.class).single();
  }

  private HttpResponse<String> register(String email, String password, String roles)
      throws IOException, InterruptedException {
    return post(
        "/auth/register",
        """
        {"email": "%s", "password": "%s", "displayName": "Ana", "roles": [%s]}
        """
            .formatted(email, password, roles));
  }

  private HttpResponse<String> login(String email, String password)
      throws IOException, InterruptedException {
    return post(
        "/auth/login",
        """
        {"email": "%s", "password": "%s"}
        """
            .formatted(email, password));
  }

  private HttpResponse<String> post(String path, String json)
      throws IOException, InterruptedException {
    String port = environment.getRequiredProperty("local.server.port");
    HttpRequest request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .header("Content-Type", "application/json")
            .POST(BodyPublishers.ofString(json))
            .build();
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(request, BodyHandlers.ofString());
    }
  }
}
