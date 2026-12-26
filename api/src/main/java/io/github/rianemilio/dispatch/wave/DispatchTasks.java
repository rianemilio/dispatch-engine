package io.github.rianemilio.dispatch.wave;

import com.github.kagkarlsson.scheduler.task.helper.OneTimeTask;
import com.github.kagkarlsson.scheduler.task.helper.Tasks;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The persisted tasks of the dispatch. Their handlers arrive with the handlers part. */
@Configuration(proxyBeanMethods = false)
class DispatchTasks {

  static final String NEXT_WAVE = "next-wave";
  static final String EXPIRE_ORDER = "expire-order";

  @Bean
  OneTimeTask<Void> nextWaveTask() {
    return Tasks.oneTime(NEXT_WAVE).execute((instance, context) -> {});
  }

  @Bean
  OneTimeTask<Void> expireOrderTask() {
    return Tasks.oneTime(EXPIRE_ORDER).execute((instance, context) -> {});
  }
}
