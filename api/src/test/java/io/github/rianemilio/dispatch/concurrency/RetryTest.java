package io.github.rianemilio.dispatch.concurrency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;

class RetryTest {

  private static final Duration BASE = Duration.ofMillis(1);
  private static final Duration CAP = Duration.ofMillis(5);

  @Test
  void retriesTransientConflictsUntilSuccess() {
    var calls = new AtomicInteger();

    String result =
        Retry.withBackoff(
            5,
            BASE,
            CAP,
            () -> {
              if (calls.incrementAndGet() < 3) {
                throw new CannotAcquireLockException("deadlock");
              }
              return "ok";
            });

    assertThat(result).isEqualTo("ok");
    assertThat(calls).hasValue(3);
  }

  @Test
  void givesUpAfterMaxAttempts() {
    var calls = new AtomicInteger();

    assertThatThrownBy(
            () ->
                Retry.withBackoff(
                    3,
                    BASE,
                    CAP,
                    () -> {
                      calls.incrementAndGet();
                      throw new CannotAcquireLockException("deadlock");
                    }))
        .isInstanceOf(CannotAcquireLockException.class);
    assertThat(calls).hasValue(3);
  }

  @Test
  void doesNotRetryNonTransientErrors() {
    var calls = new AtomicInteger();

    assertThatThrownBy(
            () ->
                Retry.withBackoff(
                    5,
                    BASE,
                    CAP,
                    () -> {
                      calls.incrementAndGet();
                      throw new DataIntegrityViolationException("constraint");
                    }))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThat(calls).hasValue(1);
  }

  @Test
  void delayNeverExceedsTheCap() {
    for (int attempt = 1; attempt <= 30; attempt++) {
      assertThat(Retry.jitteredDelayMillis(attempt, BASE, CAP)).isBetween(0L, CAP.toMillis());
    }
  }
}
