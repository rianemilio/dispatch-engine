package io.github.rianemilio.dispatch.offer;

import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class OfferRepository {

  private final JdbcClient jdbc;

  OfferRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  public boolean isAccepted(UUID orderId, long professionalId) {
    return jdbc.sql(
            """
            SELECT EXISTS (SELECT 1 FROM offers
                            WHERE order_id = :order AND professional_id = :pro
                              AND status = 'accepted')
            """)
        .param("order", orderId)
        .param("pro", professionalId)
        .query(Boolean.class)
        .single();
  }

  /** Only a pending offer can be accepted; zero rows means it expired, was invalidated, etc. */
  public boolean markAccepted(UUID orderId, long professionalId) {
    return jdbc.sql(
                """
                UPDATE offers
                   SET status = 'accepted', responded_at = now()
                 WHERE order_id = :order AND professional_id = :pro AND status = 'pending'
                """)
            .param("order", orderId)
            .param("pro", professionalId)
            .update()
        == 1;
  }

  /**
   * Used when an accept filled the professional's capacity. Returns the order of each invalidated
   * offer.
   */
  public List<UUID> invalidateOtherPending(long professionalId, UUID keepOrderId) {
    return jdbc.sql(
            """
            UPDATE offers
               SET status = 'invalidated', responded_at = now()
             WHERE professional_id = :pro AND status = 'pending' AND order_id <> :keep
            RETURNING order_id
            """)
        .param("pro", professionalId)
        .param("keep", keepOrderId)
        .query((rs, row) -> rs.getObject("order_id", UUID.class))
        .list();
  }
}
