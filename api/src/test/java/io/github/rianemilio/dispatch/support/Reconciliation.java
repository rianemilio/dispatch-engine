package io.github.rianemilio.dispatch.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Checks that the domain event log agrees with the order state: replaying the status changes ends
 * at the current status, and the accept events match who owns each order.
 */
public final class Reconciliation {

  private record StatusChange(UUID orderId, String from, String to) {}

  private Reconciliation() {}

  public static void assertHold(JdbcClient jdbc) {
    assertReplayReachesCurrentStatus(jdbc);
    assertAcceptedEventsMatchOwners(jdbc);
  }

  /** Folds order_status_changed in id order: each step must start where the last one ended. */
  private static void assertReplayReachesCurrentStatus(JdbcClient jdbc) {
    Map<UUID, String> current =
        jdbc
            .sql("SELECT id, status FROM orders")
            .query((rs, rowNum) -> Map.entry(rs.getObject(1, UUID.class), rs.getString(2)))
            .list()
            .stream()
            .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));

    Map<UUID, List<StatusChange>> changes =
        jdbc
            .sql(
                """
                SELECT order_id, payload ->> 'from', payload ->> 'to'
                  FROM domain_events
                 WHERE type = 'order_status_changed'
                 ORDER BY id
                """)
            .query((rs, rowNum) ->
                new StatusChange(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3)))
            .list()
            .stream()
            .collect(Collectors.groupingBy(StatusChange::orderId));

    for (var entry : current.entrySet()) {
      var orderId = entry.getKey();
      var status = entry.getValue();
      var history = changes.getOrDefault(orderId, List.of());
      if (history.isEmpty()) {
        continue; // the order predates the event log
      }
      String replayed = history.getFirst().from();
      for (var change : history) {
        assertThat(change.from()).as("order %s: broken chain", orderId).isEqualTo(replayed);
        replayed = change.to();
      }
      assertThat(replayed).as("order %s: replay vs state", orderId).isEqualTo(status);
    }
  }

  /** accepted minus withdrawn events must be 1 for an order with an owner and 0 otherwise. */
  private static void assertAcceptedEventsMatchOwners(JdbcClient jdbc) {
    List<UUID> mismatched =
        jdbc.sql(
                """
                SELECT o.id FROM orders o
                 WHERE (SELECT count(*) FILTER (WHERE e.type = 'offer_accepted')
                             - count(*) FILTER (WHERE e.type = 'offer_withdrawn')
                          FROM domain_events e WHERE e.order_id = o.id)
                       <> CASE WHEN o.professional_id IS NOT NULL THEN 1 ELSE 0 END
                """)
            .query((rs, rowNum) -> rs.getObject(1, UUID.class))
            .list();

    assertThat(mismatched).as("orders whose accept events do not match their owner").isEmpty();
  }
}
