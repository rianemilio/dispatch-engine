package io.github.rianemilio.dispatch.wave;

import com.github.kagkarlsson.scheduler.SchedulerClient;
import com.github.kagkarlsson.scheduler.task.helper.OneTimeTask;
import java.time.Instant;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

/**
 * Schedules the dispatch tasks. Call it inside the transaction that changes the order, so the task
 * is persisted together with the change (the scheduler joins the Spring transaction).
 *
 * <p>It always uses scheduleIfNotExists: a plain schedule that fails on a duplicate would roll back
 * the caller's connection. Every wave gets its own instance id, so waves never collide.
 */
@Component
public class DispatchScheduler {

  private final SchedulerClient client;
  private final OneTimeTask<Void> nextWaveTask;
  private final OneTimeTask<Void> expireOrderTask;

  DispatchScheduler(
      SchedulerClient client,
      @Qualifier("nextWaveTask") OneTimeTask<Void> nextWaveTask,
      @Qualifier("expireOrderTask") OneTimeTask<Void> expireOrderTask) {
    this.client = client;
    this.nextWaveTask = nextWaveTask;
    this.expireOrderTask = expireOrderTask;
  }

  /** The wave is the one just sent; the task fires when it is time for the following one. */
  public void scheduleNextWave(UUID orderId, int wave, Instant at) {
    client.scheduleIfNotExists(nextWaveTask.instance(orderId + ":" + wave), at);
  }

  public void scheduleExpiry(UUID orderId, Instant at) {
    client.scheduleIfNotExists(expireOrderTask.instance(orderId.toString()), at);
  }
}
