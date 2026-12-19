package io.github.rianemilio.dispatch;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

@SpringBootTest
@Import(PostgresTestConfig.class)
class ApplicationTest {

  @Autowired JdbcClient jdbc;

  @Test
  void runsOnPostgres16() {
    String version = jdbc.sql("SHOW server_version").query(String.class).single();

    assertThat(version).startsWith("16.");
  }

  @Test
  void appliesFlywayMigrations() {
    Integer tables =
        jdbc.sql(
                "SELECT count(*) FROM information_schema.tables WHERE table_name = 'flyway_schema_history'")
            .query(Integer.class)
            .single();

    assertThat(tables).isEqualTo(1);
  }
}
