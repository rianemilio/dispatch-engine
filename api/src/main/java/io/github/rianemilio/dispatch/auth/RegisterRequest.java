package io.github.rianemilio.dispatch.auth;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.nio.charset.StandardCharsets;
import java.util.Set;

/** The body of POST /auth/register. Nobody can sign up as admin: that role is granted by hand. */
public record RegisterRequest(
    @NotBlank @Email @Size(max = 254) String email,
    @NotNull @Size(min = 8) String password,
    @NotBlank @Size(max = 100) String displayName,
    @NotEmpty Set<@NotNull @Pattern(regexp = "client|professional") String> roles) {

  private static final int BCRYPT_MAX_BYTES = 72;

  /** BCrypt ignores everything past 72 bytes, and bytes are not characters. */
  @AssertTrue
  boolean isPasswordWithinBcryptLimit() {
    return password == null || password.getBytes(StandardCharsets.UTF_8).length <= BCRYPT_MAX_BYTES;
  }
}
