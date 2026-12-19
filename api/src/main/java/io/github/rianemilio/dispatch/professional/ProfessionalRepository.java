package io.github.rianemilio.dispatch.professional;

import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ProfessionalRepository {

  /** Load of a professional right after a reservation. */
  public record Load(int activeCount, int capacity) {
    public boolean isFull() {
      return activeCount >= capacity;
    }
  }

  private final JdbcClient jdbc;

  ProfessionalRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * Atomic check-and-increment: succeeds only while the professional is online and below capacity.
   * Empty means the reservation was refused and nothing changed.
   */
  public Optional<Load> reserveCapacity(long professionalId) {
    return jdbc.sql(
            """
            UPDATE professional_profiles
               SET active_count = active_count + 1
             WHERE id = :id AND online AND active_count < capacity
            RETURNING active_count, capacity
            """)
        .param("id", professionalId)
        .query((rs, row) -> new Load(rs.getInt("active_count"), rs.getInt("capacity")))
        .optional();
  }
}
