package io.github.rianemilio.dispatch.order;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class OrderRepository {

  private final JdbcClient jdbc;

  OrderRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * Gives the order to the professional if, and only if, it is still offered and has no owner. The
   * UPDATE takes the order row lock, so concurrent accepts queue here and re-check the predicate
   * after the winner commits.
   */
  public boolean assignIfOffered(UUID orderId, long professionalId) {
    return jdbc.sql(
                """
                UPDATE orders
                   SET status = 'assigned', professional_id = :pro, updated_at = now()
                 WHERE id = :order AND status = 'offered' AND professional_id IS NULL
                """)
            .param("order", orderId)
            .param("pro", professionalId)
            .update()
        == 1;
  }
}
