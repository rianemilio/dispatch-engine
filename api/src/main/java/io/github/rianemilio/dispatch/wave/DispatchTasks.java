package io.github.rianemilio.dispatch.wave;

import com.github.kagkarlsson.scheduler.task.helper.OneTimeTask;
import com.github.kagkarlsson.scheduler.task.helper.Tasks;
import io.github.rianemilio.dispatch.wave.DispatchScheduler.WaveRef;
import java.util.UUID;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The persisted tasks of the dispatch. A handler that schedules again uses the client of its
 * execution context, so the handlers never depend on the scheduler bean that depends on them.
 */
@Configuration(proxyBeanMethods = false)
class DispatchTasks {

  static final String NEXT_WAVE = "next-wave";
  static final String EXPIRE_ORDER = "expire-order";

  @Bean
  OneTimeTask<Void> nextWaveTask(NextWaveHandler handler) {
    return Tasks.oneTime(NEXT_WAVE)
        .execute((instance, context) -> {
          WaveRef ref = DispatchScheduler.parseNextWave(instance.getId());
          handler.handle(
              ref.orderId(), ref.wave(), new DispatchScheduler(context.getSchedulerClient()));
        });
  }

  @Bean
  OneTimeTask<Void> expireOrderTask(OrderExpiryHandler handler) {
    return Tasks.oneTime(EXPIRE_ORDER)
        .execute((instance, context) -> handler.handle(UUID.fromString(instance.getId())));
  }
}
