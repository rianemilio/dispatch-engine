package io.github.rianemilio.dispatch.auth;

import jakarta.validation.constraints.NotNull;

/** The body of POST /auth/login. */
public record LoginRequest(@NotNull String email, @NotNull String password) {}
