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

  /**
   * Locks, in id order, every pending offer an accept is about to change: the ones on the order
   * and, when the professional became full, theirs on other orders. Without a fixed order, two
   * accepts whose offers cross would deadlock.
   */
  public void lockForAccept(UUID orderId, long professionalId, boolean professionalFull) {
    jdbc.sql(
            """
            SELECT id
              FROM offers
             WHERE (order_id = :order OR (professional_id = :pro AND :full))
               AND status = 'pending'
             ORDER BY id
             FOR UPDATE
            """)
        .param("order", orderId)
        .param("pro", professionalId)
        .param("full", professionalFull)
        .query((rs, row) -> rs.getLong("id"))
        .list();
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

  /**
   * Used once the order has its owner: nobody else can accept it any more. Returns the professional
   * of each invalidated offer.
   */
  public List<Long> invalidateOthersOnOrder(UUID orderId, long keepProfessionalId) {
    return jdbc.sql(
            """
            UPDATE offers
               SET status = 'invalidated', responded_at = now()
             WHERE order_id = :order AND status = 'pending' AND professional_id <> :keep
            RETURNING professional_id
            """)
        .param("order", orderId)
        .param("keep", keepProfessionalId)
        .query((rs, row) -> rs.getLong("professional_id"))
        .list();
  }

  /** A new offer of one wave; its status defaults to pending. */
  public void insertPending(UUID orderId, long professionalId, int wave) {
    jdbc.sql(
            """
            INSERT INTO offers (order_id, professional_id, wave)
            VALUES (:order, :pro, :wave)
            """)
        .param("order", orderId)
        .param("pro", professionalId)
        .param("wave", wave)
        .update();
  }

  /**
   * Expires the pending offers up to this wave, locking them in id order like an accept does.
   * Returns the professional of each one.
   */
  public List<Long> expirePending(UUID orderId, int upToWave) {
    return jdbc.sql(
            """
            WITH locked AS (
              SELECT id FROM offers
               WHERE order_id = :order AND status = 'pending' AND wave <= :wave
               ORDER BY id
                 FOR UPDATE)
            UPDATE offers o
               SET status = 'expired', responded_at = now()
              FROM locked
             WHERE o.id = locked.id
            RETURNING o.professional_id
            """)
        .param("order", orderId)
        .param("wave", upToWave)
        .query((rs, row) -> rs.getLong("professional_id"))
        .list();
  }
}
