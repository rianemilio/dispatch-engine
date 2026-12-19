package io.github.rianemilio.dispatch;

import org.springframework.beans.BeansException;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextAware;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;

/** Real PostgreSQL for every integration test; the project never uses an in-memory database. */
@TestConfiguration(proxyBeanMethods = false)
public class PostgresTestConfig implements ApplicationContextAware {

  @Bean
  DynamicPropertyRegistrar postgresProperties() {
    return registry -> {
      registry.add("spring.datasource.url", SharedPostgres::jdbcUrl);
      registry.add("spring.datasource.username", SharedPostgres::username);
      registry.add("spring.datasource.password", SharedPostgres::password);
    };
  }

  @Override
  public void setApplicationContext(ApplicationContext context) throws BeansException {
    SharedPostgres.track(context);
  }
}
