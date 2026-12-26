package io.github.rianemilio.dispatch.concurrency;

import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;
import org.springframework.dao.ConcurrencyFailureException;

/**
 * Hand-written retry for transient database conflicts (deadlock, serialization failure) with
 * exponential backoff and full jitter. It must wrap a whole transaction, never run inside one.
 */
public final class Retry {

  private static final int DEFAULT_ATTEMPTS = 5;
  private static final Duration DEFAULT_BASE = Duration.ofMillis(10);
  private static final Duration DEFAULT_CAP = Duration.ofMillis(200);

  private Retry() {}

  /** The backoff of every write path: five attempts, from 10 ms doubling up to 200 ms. */
  public static <T> T withDefaultBackoff(Supplier<T> action) {
    return withBackoff(DEFAULT_ATTEMPTS, DEFAULT_BASE, DEFAULT_CAP, action);
  }

  public static <T> T withBackoff(
      int maxAttempts, Duration base, Duration cap, Supplier<T> action) {
    for (int attempt = 1; ; attempt++) {
      try {
        return action.get();
      } catch (ConcurrencyFailureException e) {
        if (attempt >= maxAttempts) {
          throw e;
        }
        sleep(jitteredDelayMillis(attempt, base, cap));
      }
    }
  }

  static long jitteredDelayMillis(int attempt, Duration base, Duration cap) {
    long ceiling = Math.min(cap.toMillis(), base.toMillis() << Math.min(attempt, 20));
    return ThreadLocalRandom.current().nextLong(ceiling + 1);
  }

  private static void sleep(long millis) {
    try {
      Thread.sleep(millis);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted while backing off", e);
    }
  }
}
