package io.github.rianemilio.dispatch.order;

import io.github.rianemilio.dispatch.DispatchProperties;
import io.github.rianemilio.dispatch.concurrency.Retry;
import io.github.rianemilio.dispatch.event.EventRepository;
import io.github.rianemilio.dispatch.event.EventType;
import io.github.rianemilio.dispatch.order.OrderCreationResult.Conflict;
import io.github.rianemilio.dispatch.order.OrderCreationResult.Created;
import io.github.rianemilio.dispatch.order.OrderCreationResult.Existing;
import io.github.rianemilio.dispatch.wave.DispatchScheduler;
import io.github.rianemilio.dispatch.wave.WaveDispatcher;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class OrderCreationService {

  private static final int MAX_ATTEMPTS = 5;
  private static final Duration BACKOFF_BASE = Duration.ofMillis(10);
  private static final Duration BACKOFF_CAP = Duration.ofMillis(200);
  private static final int FIRST_WAVE = 1;

  private final TransactionTemplate tx;
  private final OrderRepository orders;
  private final EventRepository events;
  private final WaveDispatcher waves;
  private final DispatchScheduler scheduler;
  private final DispatchProperties properties;

  OrderCreationService(
      TransactionTemplate tx,
      OrderRepository orders,
      EventRepository events,
      WaveDispatcher waves,
      DispatchScheduler scheduler,
      DispatchProperties properties) {
    this.tx = tx;
    this.orders = orders;
    this.events = events;
    this.waves = waves;
    this.scheduler = scheduler;
    this.properties = properties;
  }

  /**
   * PUT /orders/{requestId}: idempotent creation, scoped to the client.
   *
   * <p>Two concurrent PUTs of the same id: the second INSERT waits for the first to commit, gets an
   * empty result and takes the Existing path, so only one order and one first wave ever exist.
   */
  public OrderCreationResult createOrGet(long clientId, UUID requestId, OrderRequest request) {
    return Objects.requireNonNull(
        Retry.withBackoff(
            MAX_ATTEMPTS,
            BACKOFF_BASE,
            BACKOFF_CAP,
            () -> tx.execute(status -> createOrGetInTransaction(clientId, requestId, request))));
  }

  private OrderCreationResult createOrGetInTransaction(
      long clientId, UUID requestId, OrderRequest request) {
    Instant expiresAt = Instant.now().plus(properties.orderTtl());
    var inserted = orders.insertIfAbsent(clientId, requestId, request, expiresAt);
    if (inserted.isEmpty()) {
      return existingOrConflict(orders.findByRequest(clientId, requestId).orElseThrow(), request);
    }
    UUID orderId = inserted.get();
    events.append(orderId, EventType.ORDER_CREATED, null, Map.of());
    dispatchFirstWave(orderId, expiresAt);
    return new Created(orders.find(orderId).orElseThrow());
  }

  /** The id was used before: the same body is a repeat, a different one is a conflict. */
  private static OrderCreationResult existingOrConflict(OrderView order, OrderRequest request) {
    boolean sameBody =
        order.pickupLat() == request.pickupLat() && order.pickupLon() == request.pickupLon();
    return sameBody ? new Existing(order) : new Conflict();
  }

  /** The order row was just inserted by this transaction, so it is already locked. */
  private void dispatchFirstWave(UUID orderId, Instant expiresAt) {
    if (!orders.markOffered(orderId, FIRST_WAVE)) {
      throw new IllegalStateException("A new order " + orderId + " was not in 'created'");
    }
    events.append(
        orderId, EventType.ORDER_STATUS_CHANGED, null, Map.of("from", "created", "to", "offered"));
    waves.sendWave(orderId, FIRST_WAVE);
    scheduler.scheduleNextWave(orderId, FIRST_WAVE, Instant.now().plus(properties.waveTimeout()));
    scheduler.scheduleExpiry(orderId, expiresAt);
  }
}
