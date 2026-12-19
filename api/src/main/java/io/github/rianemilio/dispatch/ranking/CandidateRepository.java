package io.github.rianemilio.dispatch.ranking;

import java.sql.Types;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class CandidateRepository {

  private static final double EARTH_RADIUS_METERS = 6_371_000;

  private final JdbcClient jdbc;

  CandidateRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * Ranks the professionals that may receive an offer for the order, nearest first: online, with
   * spare capacity and a known location, within the radius, on a different account than the client
   * and without any offer yet for this order. A null limit means no limit.
   */
  public List<Candidate> rank(UUID orderId, double radiusMeters, @Nullable Integer limit) {
    return jdbc.sql(
            """
            SELECT p.id, d.meters
              FROM orders o
              JOIN client_profiles c ON c.id = o.client_id
              JOIN professional_profiles p
                ON p.online AND p.active_count < p.capacity AND p.user_id <> c.user_id
              JOIN professional_locations l ON l.professional_id = p.id
             CROSS JOIN LATERAL (
                   SELECT 2 * :earth * asin(sqrt(least(1,
                            power(sin(radians(l.lat - o.pickup_lat) / 2), 2)
                          + cos(radians(o.pickup_lat)) * cos(radians(l.lat))
                            * power(sin(radians(l.lon - o.pickup_lon) / 2), 2)))) AS meters) d
             WHERE o.id = :order
               AND d.meters <= :radius
               AND NOT EXISTS (SELECT 1 FROM offers f
                                WHERE f.order_id = o.id AND f.professional_id = p.id)
             ORDER BY d.meters, p.id
             LIMIT :limit
            """)
        .param("earth", EARTH_RADIUS_METERS)
        .param("order", orderId)
        .param("radius", radiusMeters)
        .param("limit", limit, Types.INTEGER)
        .query((rs, row) -> new Candidate(rs.getLong(1), rs.getDouble(2)))
        .list();
  }

  /**
   * Returns which of the given professionals are still eligible, locking them in id order so the
   * wave that sends their offers cannot race with an accept or with them going offline.
   */
  public List<Long> lockStillEligible(List<Long> professionalIds) {
    if (professionalIds.isEmpty()) {
      return List.of();
    }
    return jdbc.sql(
            """
            SELECT id FROM professional_profiles
             WHERE id IN (:ids) AND online AND active_count < capacity
             ORDER BY id
               FOR SHARE
            """)
        .param("ids", professionalIds)
        .query((rs, row) -> rs.getLong(1))
        .list();
  }
}
