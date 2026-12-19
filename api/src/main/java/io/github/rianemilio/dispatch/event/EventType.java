package io.github.rianemilio.dispatch.event;

import java.util.Locale;

/** Domain event types. The snake_case name must match the CHECK constraint of domain_events. */
public enum EventType {
  ORDER_CREATED,
  ORDER_STATUS_CHANGED,
  OFFER_SENT,
  OFFER_ACCEPTED,
  OFFER_DECLINED,
  OFFER_EXPIRED,
  OFFER_INVALIDATED,
  OFFER_WITHDRAWN;

  public String dbValue() {
    return name().toLowerCase(Locale.ROOT);
  }
}
