package io.github.rianemilio.dispatch;

import com.github.kagkarlsson.scheduler.Scheduler;
import com.github.kagkarlsson.scheduler.task.Task;
import java.time.Duration;
import java.util.List;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.datasource.TransactionAwareDataSourceProxy;

/**
 * Wires db-scheduler by hand: its Spring Boot starter does not auto-configure on Spring Boot 4.
 * Every {@link Task} bean is registered, and the scheduler is also the {@code SchedulerClient}.
 */
@Configuration(proxyBeanMethods = false)
class SchedulerConfig {

  @DependsOnDatabaseInitialization
  @Bean(initMethod = "start", destroyMethod = "stop")
  Scheduler scheduler(
      DataSource dataSource,
      List<Task<?>> tasks,
      @Value("${dispatch.scheduler.polling-interval:10s}") Duration pollingInterval) {
    // The proxy joins the caller's Spring transaction, so a task is scheduled atomically with the
    // state change; the scheduler must never commit a connection that Spring manages.
    return Scheduler.create(new TransactionAwareDataSourceProxy(dataSource), tasks)
        .pollingInterval(pollingInterval)
        .commitWhenAutocommitDisabled(false)
        .build();
  }
}
