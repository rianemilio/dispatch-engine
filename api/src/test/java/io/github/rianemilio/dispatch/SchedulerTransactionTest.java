package io.github.rianemilio.dispatch;

import static org.assertj.core.api.Assertions.assertThat;

import com.github.kagkarlsson.scheduler.SchedulerClient;
import com.github.kagkarlsson.scheduler.task.helper.OneTimeTask;
import com.github.kagkarlsson.scheduler.task.helper.Tasks;
import io.github.rianemilio.dispatch.support.TestData;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@Import({PostgresTestConfig.class, SchedulerTransactionTest.ProbeTaskConfig.class})
class SchedulerTransactionTest {

  /** A task that never runs: every test schedules it one hour ahead. */
  @TestConfiguration(proxyBeanMethods = false)
  static class ProbeTaskConfig {
    @Bean
    OneTimeTask<Void> txProbeTask() {
      return Tasks.oneTime("tx-probe").execute((instance, context) -> {});
    }
  }

  @Autowired SchedulerClient client;
  @Autowired OneTimeTask<Void> txProbeTask;
  @Autowired TransactionTemplate tx;
  @Autowired JdbcClient jdbc;

  private TestData data;

  @BeforeEach
  void clean() {
    data = new TestData(jdbc);
    data.reset();
  }

  @Test
  void taskScheduledInsideARolledBackTransaction_leavesNothing() {
    tx.executeWithoutResult(status -> {
      client.scheduleIfNotExists(txProbeTask.instance("a"), inOneHour());
      status.setRollbackOnly();
    });
    assertThat(scheduledTasks()).isZero();
  }

  @Test
  void taskScheduledInsideACommittedTransaction_persists() {
    tx.executeWithoutResult(status -> {
      client.scheduleIfNotExists(txProbeTask.instance("a"), inOneHour());
    });
    assertThat(scheduledTasks()).isEqualTo(1);
  }

  @Test
  void taskAndStateChangeRollBackTogether() {
    UUID order = data.createOfferedOrder(data.createClient());

    tx.executeWithoutResult(status -> {
      jdbc.sql("UPDATE orders SET status = 'cancelled' WHERE id = :id").param("id", order).update();
      client.scheduleIfNotExists(txProbeTask.instance("b"), inOneHour());
      status.setRollbackOnly();
    });

    assertThat(
            jdbc.sql("SELECT status FROM orders WHERE id = :id")
                .param("id", order)
                .query(String.class)
                .single())
        .isEqualTo("offered");
    assertThat(scheduledTasks()).isZero();
  }

  private static Instant inOneHour() {
    return Instant.now().plus(Duration.ofHours(1));
  }

  private long scheduledTasks() {
    return jdbc.sql("SELECT count(*) FROM scheduled_tasks").query(Long.class).single();
  }
}
