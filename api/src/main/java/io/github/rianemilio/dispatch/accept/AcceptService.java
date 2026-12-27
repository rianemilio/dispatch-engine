package io.github.rianemilio.dispatch.accept;

import io.github.rianemilio.dispatch.accept.AcceptResult.Accepted;
import io.github.rianemilio.dispatch.accept.AcceptResult.Reason;
import io.github.rianemilio.dispatch.accept.AcceptResult.Rejected;
import io.github.rianemilio.dispatch.concurrency.Retry;
import io.github.rianemilio.dispatch.event.EventRepository;
import io.github.rianemilio.dispatch.event.EventType;
import io.github.rianemilio.dispatch.offer.OfferRepository;
import io.github.rianemilio.dispatch.order.OrderRepository;
import io.github.rianemilio.dispatch.professional.ProfessionalRepository;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The single accept implementation. It proves both invariants with conditional UPDATEs: the order
 * has no owner yet, and the professional still has capacity.
 *
 * <p>Lock order is always order, then professional, then offers. Every code path that touches more
 * than one of them must follow it, and offers are locked in id order: together, that is what rules
 * out deadlocks between accepts.
 */
@Service
public class AcceptService {

  private final TransactionTemplate tx;
  private final OrderRepository orders;
  private final ProfessionalRepository professionals;
  private final OfferRepository offers;
  private final EventRepository events;

  AcceptService(
      TransactionTemplate tx,
      OrderRepository orders,
      ProfessionalRepository professionals,
      OfferRepository offers,
      EventRepository events) {
    this.tx = tx;
    this.orders = orders;
    this.professionals = professionals;
    this.offers = offers;
    this.events = events;
  }

  public AcceptResult accept(UUID orderId, long professionalId) {
    return Retry.withDefaultBackoff(() -> acceptOnce(orderId, professionalId));
  }

  /** One attempt with no retry: tests use it to prove that accepts do not deadlock. */
  AcceptResult acceptOnce(UUID orderId, long professionalId) {
    return Objects.requireNonNull(
        tx.execute(status -> acceptInTransaction(status, orderId, professionalId)));
  }

  private AcceptResult acceptInTransaction(
      TransactionStatus status, UUID orderId, long professionalId) {
    if (offers.isAccepted(orderId, professionalId)) {
      return new Accepted(orderId, professionalId);
    }
    // The JVM clock, the same one the order deadline and the expiry task are based on.
    if (!orders.assignIfOffered(orderId, professionalId, Instant.now())) {
      return reject(status, Reason.ORDER_UNAVAILABLE);
    }
    var load = professionals.reserveCapacity(professionalId);
    if (load.isEmpty()) {
      return reject(status, Reason.NO_CAPACITY);
    }
    offers.lockForAccept(orderId, professionalId, load.get().isFull());
    if (!offers.markAccepted(orderId, professionalId)) {
      return reject(status, Reason.OFFER_NOT_PENDING);
    }

    // All three guards passed: from here on nothing can roll back, so events are only
    // written on the success path and a refused accept leaves no event behind.
    events.append(orderId, EventType.OFFER_ACCEPTED, professionalId, Map.of());
    events.append(
        orderId,
        EventType.ORDER_STATUS_CHANGED,
        professionalId,
        Map.of("from", "offered", "to", "assigned"));
    invalidateUnreachableOffers(orderId, professionalId, load.get().isFull());
    return new Accepted(orderId, professionalId);
  }

  /**
   * Nobody else can win this order now, and a full professional cannot win any other one: their
   * pending offers would otherwise stay open forever.
   */
  private void invalidateUnreachableOffers(
      UUID orderId, long professionalId, boolean capacityFull) {
    for (long other : offers.invalidateOthersOnOrder(orderId, professionalId)) {
      events.append(
          orderId, EventType.OFFER_INVALIDATED, other, Map.of("reason", "order_assigned"));
    }
    if (!capacityFull) {
      return;
    }
    for (UUID invalidated : offers.invalidateOtherPending(professionalId, orderId)) {
      events.append(
          invalidated,
          EventType.OFFER_INVALIDATED,
          professionalId,
          Map.of("reason", "capacity_full"));
    }
  }

  /** Rolls back the steps that already ran, so a refused accept leaves no trace. */
  private static AcceptResult reject(TransactionStatus status, Reason reason) {
    status.setRollbackOnly();
    return new Rejected(reason);
  }
}
