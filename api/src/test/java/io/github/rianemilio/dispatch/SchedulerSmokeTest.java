package io.github.rianemilio.dispatch;

import static org.assertj.core.api.Assertions.assertThat;

import com.github.kagkarlsson.scheduler.SchedulerClient;
import com.github.kagkarlsson.scheduler.task.helper.OneTimeTask;
import com.github.kagkarlsson.scheduler.task.helper.Tasks;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

@SpringBootTest(properties = "dispatch.scheduler.polling-interval=200ms")
@Import({PostgresTestConfig.class, SchedulerSmokeTest.SmokeTaskConfig.class})
class SchedulerSmokeTest {

  static final CountDownLatch EXECUTED = new CountDownLatch(1);

  @TestConfiguration(proxyBeanMethods = false)
  static class SmokeTaskConfig {
    @Bean
    OneTimeTask<Void> smokeTask() {
      return Tasks.oneTime("smoke").execute((instance, context) -> EXECUTED.countDown());
    }
  }

  @Autowired SchedulerClient client;
  @Autowired OneTimeTask<Void> smokeTask;

  @Test
  void persistedTaskRunsOnPostgres() throws InterruptedException {
    client.scheduleIfNotExists(smokeTask.instance("1"), Instant.now().plus(Duration.ofMillis(300)));

    assertThat(EXECUTED.await(10, TimeUnit.SECONDS)).isTrue();
  }
}
