package io.github.rianemilio.dispatch.auth;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class JwtPropertiesTest {

  @ParameterizedTest
  @ValueSource(strings = {"", "only-31-bytes-is-not-enough-abc"})
  void missingOrShortSecret_isRefused(String secret) {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> new JwtProperties(secret, Duration.ofMinutes(15)))
        .withMessageContaining("DISPATCH_JWT_SECRET");
  }

  @Test
  void secretWith32Bytes_isAccepted() {
    assertThatCode(() -> new JwtProperties("a".repeat(32), Duration.ofMinutes(15)))
        .doesNotThrowAnyException();
  }
}
