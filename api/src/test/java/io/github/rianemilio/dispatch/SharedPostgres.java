package io.github.rianemilio.dispatch;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * One PostgreSQL container for the whole test JVM, instead of one per Spring context: it starts
 * once, and every cached context connects to it.
 *
 * <p>Ryuk is disabled (rootless Podman), so nothing else would stop the container. A single
 * shutdown hook closes every Spring context first and only then stops the container; with one
 * container per context the database used to vanish while the contexts' schedulers were still
 * polling it.
 */
final class SharedPostgres {

  private static final PostgreSQLContainer CONTAINER =
      new PostgreSQLContainer("postgres:16-alpine");
  private static final Set<ConfigurableApplicationContext> CONTEXTS = ConcurrentHashMap.newKeySet();

  static {
    CONTAINER.start();
    Runtime.getRuntime().addShutdownHook(new Thread(SharedPostgres::shutdown, "postgres-shutdown"));
  }

  private SharedPostgres() {}

  static String jdbcUrl() {
    return CONTAINER.getJdbcUrl();
  }

  static String username() {
    return CONTAINER.getUsername();
  }

  static String password() {
    return CONTAINER.getPassword();
  }

  /** Remembers a context so the shutdown hook can close it before stopping the container. */
  static void track(ApplicationContext context) {
    if (context instanceof ConfigurableApplicationContext configurable) {
      CONTEXTS.add(configurable);
    }
  }

  private static void shutdown() {
    // close() is idempotent and waits if Spring's own hook is already closing the same context
    CONTEXTS.forEach(ConfigurableApplicationContext::close);
    CONTAINER.stop();
  }
}
