package io.github.rianemilio.dispatch.support;

import static org.assertj.core.api.Assertions.assertThat;

import org.springframework.jdbc.core.simple.JdbcClient;

/** The invariants that must hold after any concurrent scenario, checked straight from the data. */
public final class Invariants {

  private static final String ACTIVE = "('assigned', 'en_route', 'in_progress')";

  private Invariants() {}

  public static void assertHold(JdbcClient jdbc) {
    assertThat(
            jdbc.sql("SELECT count(*) FROM professional_profiles WHERE active_count > capacity")
                .query(Long.class)
                .single())
        .as("professionals above capacity")
        .isZero();

    assertThat(
            jdbc.sql(
                    """
                    SELECT count(*) FROM professional_profiles p
                     WHERE p.active_count <> (SELECT count(*) FROM orders o
                                               WHERE o.professional_id = p.id
                                                 AND o.status IN %s)
                    """
                        .formatted(ACTIVE))
                .query(Long.class)
                .single())
        .as("professionals whose active_count differs from their active orders")
        .isZero();

    assertThat(
            jdbc.sql(
                    """
                    SELECT count(*) FROM orders o
                     WHERE o.status IN %s
                       AND (SELECT count(*) FROM offers f
                             WHERE f.order_id = o.id AND f.status = 'accepted') <> 1
                    """
                        .formatted(ACTIVE))
                .query(Long.class)
                .single())
        .as("active orders without exactly one accepted offer")
        .isZero();

    assertThat(
            jdbc.sql(
                    """
                    SELECT count(*) FROM (SELECT order_id FROM offers
                                           WHERE status = 'accepted'
                                           GROUP BY order_id HAVING count(*) > 1) d
                    """)
                .query(Long.class)
                .single())
        .as("orders with more than one accepted offer")
        .isZero();
  }
}
