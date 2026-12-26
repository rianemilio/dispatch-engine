package io.github.rianemilio.dispatch.wave;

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

/** Ends an order nobody accepted in time. An order that was assigned meanwhile is left alone. */
@Component
public class OrderExpiryHandler {

  private final TransactionTemplate tx;
  private final OrderRepository orders;
  private final OfferRepository offers;
  private final EventRepository events;

  OrderExpiryHandler(
      TransactionTemplate tx,
      OrderRepository orders,
      OfferRepository offers,
      EventRepository events) {
    this.tx = tx;
    this.orders = orders;
    this.offers = offers;
    this.events = events;
  }

  /** Returns false when the order is no longer offered or its deadline has not passed. */
  public boolean handle(UUID orderId) {
    return Objects.requireNonNull(
        Retry.withDefaultBackoff(() -> tx.execute(status -> handleInTransaction(orderId))));
  }

  private boolean handleInTransaction(UUID orderId) {
    // The JVM clock, not the database's: it is the clock that decided the task was due.
    var wave = orders.markExpired(orderId, Instant.now());
    if (wave.isEmpty()) {
      return false;
    }
    events.append(
        orderId, EventType.ORDER_STATUS_CHANGED, null, Map.of("from", "offered", "to", "expired"));
    for (long professionalId : offers.expirePending(orderId, wave.get())) {
      events.append(
          orderId, EventType.OFFER_EXPIRED, professionalId, Map.of("reason", "order_expired"));
    }
    return true;
  }
}
