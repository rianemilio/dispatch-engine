package io.github.rianemilio.dispatch.accept;

import java.util.UUID;

public sealed interface AcceptResult {

  /** Also returned when the same offer is accepted again: accepting is idempotent. */
  record Accepted(UUID orderId, long professionalId) implements AcceptResult {}

  record Rejected(Reason reason) implements AcceptResult {}

  enum Reason {
    ORDER_UNAVAILABLE,
    NO_CAPACITY,
    OFFER_NOT_PENDING
  }
}
