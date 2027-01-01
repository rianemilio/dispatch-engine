package io.github.rianemilio.dispatch.auth;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/auth")
class AuthController {

  private final RegistrationService registration;
  private final LoginService login;

  AuthController(RegistrationService registration, LoginService login) {
    this.registration = registration;
    this.login = login;
  }

  @PostMapping("/register")
  @ResponseStatus(HttpStatus.CREATED)
  void register(@Valid @RequestBody RegisterRequest request) {
    if (!registration.register(request)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "E-mail already registered");
    }
  }

  @PostMapping("/login")
  TokenResponse login(@Valid @RequestBody LoginRequest request) {
    return login
        .login(request.email(), request.password())
        .map(TokenResponse::new)
        .orElseThrow(() ->
            new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid e-mail or password"));
  }
}
