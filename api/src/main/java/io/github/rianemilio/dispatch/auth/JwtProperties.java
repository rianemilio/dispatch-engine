package io.github.rianemilio.dispatch.auth;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Access token settings. The secret has no usable default on purpose: without {@code
 * DISPATCH_JWT_SECRET} the application must not start, instead of signing with a public key.
 */
@ConfigurationProperties(prefix = "dispatch.jwt")
public record JwtProperties(
    @DefaultValue("") String secret, @DefaultValue("15m") Duration accessTokenTtl) {

  /** HS256 needs a key at least as long as its 256-bit output. */
  private static final int MIN_SECRET_BYTES = 32;

  public JwtProperties {
    if (secret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
      throw new IllegalArgumentException(
          "dispatch.jwt.secret (DISPATCH_JWT_SECRET) must have at least 32 bytes");
    }
  }
}
