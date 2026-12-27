package io.github.rianemilio.dispatch.order;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class OrderRepository {

  private static final String SELECT_VIEW =
      "SELECT id, status, pickup_lat, pickup_lon, wave, expires_at FROM orders";

  private final JdbcClient jdbc;

  OrderRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * Gives the order to the professional if, and only if, it is still offered, has no owner and its
   * deadline has not passed. The UPDATE takes the order row lock, so concurrent accepts queue here
   * and re-check the predicate after the winner commits.
   *
   * <p>The deadline is checked here and not left to the expiry task, which may run up to a polling
   * interval late: an accept in that window would otherwise win an order that already expired.
   */
  public boolean assignIfOffered(UUID orderId, long professionalId, Instant now) {
    return jdbc.sql(
                """
                UPDATE orders
                   SET status = 'assigned', professional_id = :pro, updated_at = now()
                 WHERE id = :order AND status = 'offered' AND professional_id IS NULL
                   AND expires_at > :now
                """)
            .param("order", orderId)
            .param("pro", professionalId)
            .param("now", utc(now))
            .update()
        == 1;
  }

  /** Inserts a 'created' order; empty when this client already used the request id. */
  public Optional<UUID> insertIfAbsent(
      long clientId, UUID requestId, OrderRequest request, Instant expiresAt) {
    return jdbc.sql(
            """
            INSERT INTO orders (client_id, client_request_id, pickup_lat, pickup_lon, expires_at)
            VALUES (:client, :request, :lat, :lon, :expires)
            ON CONFLICT (client_id, client_request_id) DO NOTHING
            RETURNING id
            """)
        .param("client", clientId)
        .param("request", requestId)
        .param("lat", request.pickupLat())
        .param("lon", request.pickupLon())
        .param("expires", utc(expiresAt))
        .query(UUID.class)
        .optional();
  }

  public Optional<OrderView> findByRequest(long clientId, UUID requestId) {
    return jdbc.sql(SELECT_VIEW + " WHERE client_id = :client AND client_request_id = :request")
        .param("client", clientId)
        .param("request", requestId)
        .query(OrderRepository::toView)
        .optional();
  }

  public Optional<OrderView> find(UUID orderId) {
    return jdbc.sql(SELECT_VIEW + " WHERE id = :id")
        .param("id", orderId)
        .query(OrderRepository::toView)
        .optional();
  }

  /** Created to offered, recording the wave; false when the order was not 'created'. */
  public boolean markOffered(UUID orderId, int wave) {
    return jdbc.sql(
                """
                UPDATE orders
                   SET status = 'offered', wave = :wave, updated_at = now()
                 WHERE id = :id AND status = 'created'
                """)
            .param("id", orderId)
            .param("wave", wave)
            .update()
        == 1;
  }

  /**
   * Moves an offered order from this wave to the next while its deadline has not passed. The UPDATE
   * takes the order row lock, so it serializes with accept. Returns the deadline, or empty when the
   * order is no longer in that state.
   */
  public Optional<Instant> advanceWave(UUID orderId, int wave, Instant now) {
    return jdbc.sql(
            """
            UPDATE orders
               SET wave = wave + 1, updated_at = now()
             WHERE id = :id AND status = 'offered' AND wave = :wave AND expires_at > :now
            RETURNING expires_at
            """)
        .param("id", orderId)
        .param("wave", wave)
        .param("now", utc(now))
        .query((rs, row) -> rs.getObject("expires_at", OffsetDateTime.class).toInstant())
        .optional();
  }

  /** Offered to expired once the deadline passed. Returns the order's wave, or empty if refused. */
  public Optional<Integer> markExpired(UUID orderId, Instant now) {
    return jdbc.sql(
            """
            UPDATE orders
               SET status = 'expired', updated_at = now()
             WHERE id = :id AND status = 'offered' AND expires_at <= :now
            RETURNING wave
            """)
        .param("id", orderId)
        .param("now", utc(now))
        .query(Integer.class)
        .optional();
  }

  private static OffsetDateTime utc(Instant instant) {
    return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  private static OrderView toView(ResultSet rs, int row) throws SQLException {
    return new OrderView(
        rs.getObject("id", UUID.class),
        rs.getString("status"),
        rs.getDouble("pickup_lat"),
        rs.getDouble("pickup_lon"),
        rs.getInt("wave"),
        rs.getObject("expires_at", OffsetDateTime.class).toInstant());
  }
}
