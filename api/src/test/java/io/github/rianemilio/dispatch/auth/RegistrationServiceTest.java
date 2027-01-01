package io.github.rianemilio.dispatch.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import io.github.rianemilio.dispatch.PostgresTestConfig;
import io.github.rianemilio.dispatch.support.ConcurrentRunner;
import io.github.rianemilio.dispatch.support.TestData;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

@SpringBootTest
@Import(PostgresTestConfig.class)
class RegistrationServiceTest {

  private static final int CONTENDERS = 4;

  @Autowired RegistrationService registration;
  @Autowired JdbcClient jdbc;

  @BeforeEach
  void cleanDatabase() {
    new TestData(jdbc).reset();
  }

  @Test
  void eachRole_getsItsProfile() {
    assertThat(registration.register(request("client@test.dev", Set.of("client")))).isTrue();
    assertThat(count("client_profiles")).isEqualTo(1);
    assertThat(count("professional_profiles")).isZero();

    assertThat(registration.register(request("pro@test.dev", Set.of("professional")))).isTrue();
    assertThat(count("client_profiles")).isEqualTo(1);
    assertThat(count("professional_profiles")).isEqualTo(1);
  }

  @Test
  void passwordIsStoredHashed() {
    registration.register(request("client@test.dev", Set.of("client")));

    String stored = jdbc.sql("SELECT password_hash FROM users").query(String.class).single();
    assertThat(stored).startsWith("$2").doesNotContain("correct horse");
  }

  @RepeatedTest(5)
  void concurrentSignUpsWithOneEmail_createOneAccount() throws Exception {
    Callable<Boolean> signUp =
        () -> registration.register(request("same@test.dev", Set.of("client", "professional")));

    List<Boolean> results = ConcurrentRunner.runTogether(Collections.nCopies(CONTENDERS, signUp));

    assertThat(results).containsOnlyOnce(true).hasSize(CONTENDERS);
    assertThat(count("users")).isEqualTo(1);
    assertThat(count("user_roles")).isEqualTo(2);
    assertThat(count("client_profiles")).isEqualTo(1);
    assertThat(count("professional_profiles")).isEqualTo(1);
  }

  @Test
  void failureHalfway_leavesNoUserBehind() {
    // The service is called directly, so the database CHECK is what refuses this role.
    assertThatExceptionOfType(DataIntegrityViolationException.class)
        .isThrownBy(() -> registration.register(request("x@test.dev", Set.of("unknown"))));

    assertThat(count("users")).isZero();
  }

  private static RegisterRequest request(String email, Set<String> roles) {
    return new RegisterRequest(email, "correct horse", "Ana", roles);
  }

  private int count(String table) {
    return jdbc.sql("SELECT count(*) FROM " + table).query(Integer.class).single();
  }
}
