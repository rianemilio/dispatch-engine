package io.github.rianemilio.dispatch.wave;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.rianemilio.dispatch.PostgresTestConfig;
import io.github.rianemilio.dispatch.order.OrderCreationResult.Created;
import io.github.rianemilio.dispatch.order.OrderCreationService;
import io.github.rianemilio.dispatch.order.OrderRequest;
import io.github.rianemilio.dispatch.support.Invariants;
import io.github.rianemilio.dispatch.support.Reconciliation;
import io.github.rianemilio.dispatch.support.TestData;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * The real scheduler runs the tasks: this covers what the direct handler tests skip, the wiring
 * from task to handler, the instance id parsing and scheduling through the execution context.
 *
 * <p>Other test contexts keep their own schedulers polling the same database, with the default 15 s
 * wave timeout, and any of them may pick a task up. The assertions hold whichever does.
 */
@SpringBootTest(
    properties = {"dispatch.scheduler.polling-interval=200ms", "dispatch.wave-timeout=500ms"})
@Import(PostgresTestConfig.class)
class DispatchTasksFireTest {

  private static final double LAT = -23.5505;
  private static final double LON = -46.6333;
  private static final Duration WAIT = Duration.ofSeconds(15);

  @Autowired OrderCreationService creation;
  @Autowired JdbcClient jdbc;

  private TestData data;

  @BeforeEach
  void cleanDatabase() {
    data = new TestData(jdbc);
    data.reset();
  }

  @Test
  void theScheduledTasksAdvanceTheWaveAndThenExpireTheOrder() {
    for (int i = 1; i <= 5; i++) {
      long professional = data.createProfessional(true, 1);
      data.setLocation(professional, LAT + i * 0.001, LON);
    }
    var created =
        creation.createOrGet(data.createClient(), UUID.randomUUID(), new OrderRequest(LAT, LON));
    UUID order = ((Created) created).order().id();

    // One snapshot: the wave moved on and the handler scheduled the task of its own wave.
    await().atMost(WAIT).until(() -> waveAdvancedWithItsTaskScheduled(order));

    jdbc.sql("UPDATE orders SET expires_at = now() - interval '1 second' WHERE id = :id")
        .param("id", order)
        .update();
    jdbc.sql(
            """
            UPDATE scheduled_tasks SET execution_time = now()
             WHERE task_name = 'expire-order' AND task_instance = :id
            """)
        .param("id", order.toString())
        .update();
    await().atMost(WAIT).until(() -> "expired".equals(statusOf(order)));

    assertThat(pendingOffers(order)).isZero();
    Invariants.assertHold(jdbc);
    Reconciliation.assertHold(jdbc);
  }

  private boolean waveAdvancedWithItsTaskScheduled(UUID order) {
    return jdbc.sql(
            """
            SELECT o.wave >= 2 AND EXISTS (
                     SELECT 1 FROM scheduled_tasks t
                      WHERE t.task_name = 'next-wave' AND t.task_instance = o.id || ':' || o.wave)
              FROM orders o WHERE o.id = :id
            """)
        .param("id", order)
        .query(Boolean.class)
        .single();
  }

  private String statusOf(UUID order) {
    return jdbc.sql("SELECT status FROM orders WHERE id = :id")
        .param("id", order)
        .query(String.class)
        .single();
  }

  private long pendingOffers(UUID order) {
    return jdbc.sql("SELECT count(*) FROM offers WHERE order_id = :id AND status = 'pending'")
        .param("id", order)
        .query(Long.class)
        .single();
  }
}
