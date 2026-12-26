package io.github.rianemilio.dispatch;

import java.time.Duration;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Dispatch policy. A single wave mechanism covers every policy of the experiment: size 1 is
 * sequential, N is waves, and 0 is a broadcast to everyone in range.
 */
@ConfigurationProperties(prefix = "dispatch")
public record DispatchProperties(
    @DefaultValue("3") int waveSize,
    @DefaultValue("15s") Duration waveTimeout,
    @DefaultValue("2m") Duration orderTtl,
    @DefaultValue("5000") double radiusMeters) {

  /** The ranking limit for one wave; null means everyone in range. */
  public @Nullable Integer waveLimit() {
    return waveSize == 0 ? null : waveSize;
  }
}
