package io.github.rianemilio.dispatch.event;

import java.sql.Types;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

/**
 * Appends to the domain event log, which doubles as the transactional outbox. It must be called
 * inside the transaction that changes the state, so the event commits or rolls back with it.
 */
@Repository
public class EventRepository {

  private final JdbcClient jdbc;
  private final JsonMapper json;

  EventRepository(JdbcClient jdbc, JsonMapper json) {
    this.jdbc = jdbc;
    this.json = json;
  }

  /** Returns the id of the new event. */
  public long append(
      UUID orderId, EventType type, @Nullable Long professionalId, Map<String, Object> payload) {
    return jdbc.sql(
            """
            INSERT INTO domain_events (order_id, type, professional_id, payload)
            VALUES (:order, :type, :pro, CAST(:payload AS jsonb))
            RETURNING id
            """)
        .param("order", orderId)
        .param("type", type.dbValue())
        .param("pro", professionalId, Types.BIGINT)
        .param("payload", json.writeValueAsString(payload))
        .query(Long.class)
        .single();
  }
}
