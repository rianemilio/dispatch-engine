package io.github.rianemilio.dispatch.wave;

import com.github.kagkarlsson.scheduler.SchedulerClient;
import com.github.kagkarlsson.scheduler.task.TaskInstance;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Schedules the dispatch tasks. Call it inside the transaction that changes the order, so the task
 * is persisted together with the change (the scheduler joins the Spring transaction).
 *
 * <p>It always uses scheduleIfNotExists: a plain schedule that fails on a duplicate would roll back
 * the caller's connection. Every wave gets its own instance id, so waves never collide.
 *
 * <p>Instances are built from the task names, not the task beans: the tasks call handlers that
 * schedule again, and depending on the beans here would close a construction cycle.
 */
@Component
public class DispatchScheduler {

  private static final char WAVE_SEPARATOR = ':';

  private final SchedulerClient client;

  /** Handlers pass the client of their execution context, the scheduler that is running them. */
  DispatchScheduler(SchedulerClient client) {
    this.client = client;
  }

  /** The wave is the one just sent; the task fires when it is time for the following one. */
  public void scheduleNextWave(UUID orderId, int wave, Instant at) {
    String id = orderId.toString() + WAVE_SEPARATOR + wave;
    client.scheduleIfNotExists(new TaskInstance<Void>(DispatchTasks.NEXT_WAVE, id), at);
  }

  public void scheduleExpiry(UUID orderId, Instant at) {
    client.scheduleIfNotExists(
        new TaskInstance<Void>(DispatchTasks.EXPIRE_ORDER, orderId.toString()), at);
  }

  /** The reverse of the next-wave instance id, "order:wave". */
  static WaveRef parseNextWave(String instanceId) {
    int separator = instanceId.lastIndexOf(WAVE_SEPARATOR);
    return new WaveRef(
        UUID.fromString(instanceId.substring(0, separator)),
        Integer.parseInt(instanceId.substring(separator + 1)));
  }

  record WaveRef(UUID orderId, int wave) {}
}
