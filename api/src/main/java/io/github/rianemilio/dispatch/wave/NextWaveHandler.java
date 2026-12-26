package io.github.rianemilio.dispatch.wave;

import io.github.rianemilio.dispatch.DispatchProperties;
import io.github.rianemilio.dispatch.concurrency.Retry;
import io.github.rianemilio.dispatch.event.EventRepository;
import io.github.rianemilio.dispatch.event.EventType;
import io.github.rianemilio.dispatch.offer.OfferRepository;
import io.github.rianemilio.dispatch.order.OrderRepository;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Runs when a wave timed out without an accept: it sends the next wave and expires the offers of
 * the previous ones. A task may fire late or twice, so the state is revalidated on the order row.
 */
@Component
public class NextWaveHandler {

  private final TransactionTemplate tx;
  private final OrderRepository orders;
  private final OfferRepository offers;
  private final EventRepository events;
  private final WaveDispatcher waves;
  private final DispatchProperties properties;

  NextWaveHandler(
      TransactionTemplate tx,
      OrderRepository orders,
      OfferRepository offers,
      EventRepository events,
      WaveDispatcher waves,
      DispatchProperties properties) {
    this.tx = tx;
    this.orders = orders;
    this.offers = offers;
    this.events = events;
    this.waves = waves;
    this.properties = properties;
  }

  /** Returns false when the task was stale: the order moved on, or it already expired. */
  public boolean handle(UUID orderId, int wave, DispatchScheduler scheduler) {
    return Objects.requireNonNull(
        Retry.withDefaultBackoff(
            () -> tx.execute(status -> handleInTransaction(orderId, wave, scheduler))));
  }

  private boolean handleInTransaction(UUID orderId, int wave, DispatchScheduler scheduler) {
    Instant now = Instant.now();
    // Locks the order and checks status, wave and deadline in one statement, like accept does.
    var expiresAt = orders.advanceWave(orderId, wave, now);
    if (expiresAt.isEmpty()) {
      return false;
    }
    int next = wave + 1;
    // The new wave locks professionals, so it goes before touching offers (order, pro, offers).
    waves.sendWave(orderId, next);
    for (long professionalId : offers.expirePending(orderId, wave)) {
      events.append(
          orderId, EventType.OFFER_EXPIRED, professionalId, Map.of("reason", "wave_timeout"));
    }
    Instant nextAt = now.plus(properties.waveTimeout());
    if (nextAt.isBefore(expiresAt.get())) {
      scheduler.scheduleNextWave(orderId, next, nextAt);
    }
    return true;
  }
}
