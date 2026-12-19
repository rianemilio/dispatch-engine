package io.github.rianemilio.dispatch.support;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Plain-SQL fixtures, so tests do not depend on the production repositories they exercise. */
public class TestData {

  private final JdbcClient jdbc;

  public TestData(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /** Wipes accounts and everything that references them, plus the persisted scheduler tasks. */
  public void reset() {
    jdbc.sql("TRUNCATE users, scheduled_tasks CASCADE").update();
  }

  public long createProfessional(boolean online, int capacity) {
    return jdbc.sql(
            """
            INSERT INTO professional_profiles (user_id, display_name, online, capacity)
            VALUES (:user, 'pro', :online, :capacity)
            RETURNING id
            """)
        .param("user", createUser())
        .param("online", online)
        .param("capacity", capacity)
        .query(Long.class)
        .single();
  }

  public long createClient() {
    return jdbc.sql(
            """
            INSERT INTO client_profiles (user_id, display_name)
            VALUES (:user, 'client')
            RETURNING id
            """)
        .param("user", createUser())
        .query(Long.class)
        .single();
  }

  public UUID createOfferedOrder(long clientId) {
    return createOfferedOrderAt(clientId, -23.55, -46.63);
  }

  public UUID createOfferedOrderAt(long clientId, double lat, double lon) {
    return jdbc.sql(
            """
            INSERT INTO orders (client_id, client_request_id, status, pickup_lat, pickup_lon,
                                expires_at)
            VALUES (:client, gen_random_uuid(), 'offered', :lat, :lon,
                    now() + interval '2 minutes')
            RETURNING id
            """)
        .param("client", clientId)
        .param("lat", lat)
        .param("lon", lon)
        .query(UUID.class)
        .single();
  }

  /** Creates or moves the single location row of a professional. */
  public void setLocation(long professionalId, double lat, double lon) {
    jdbc.sql(
            """
            INSERT INTO professional_locations (professional_id, lat, lon)
            VALUES (:pro, :lat, :lon)
            ON CONFLICT (professional_id)
            DO UPDATE SET lat = EXCLUDED.lat, lon = EXCLUDED.lon, updated_at = now()
            """)
        .param("pro", professionalId)
        .param("lat", lat)
        .param("lon", lon)
        .update();
  }

  /** A professional profile on the same login account as the given client profile. */
  public long createProfessionalOnSameAccountAs(long clientId) {
    return jdbc.sql(
            """
            INSERT INTO professional_profiles (user_id, display_name, online)
            SELECT user_id, 'pro', true FROM client_profiles WHERE id = :client
            RETURNING id
            """)
        .param("client", clientId)
        .query(Long.class)
        .single();
  }

  public void createPendingOffer(UUID orderId, long professionalId) {
    jdbc.sql(
            """
            INSERT INTO offers (order_id, professional_id, wave)
            VALUES (:order, :pro, 1)
            """)
        .param("order", orderId)
        .param("pro", professionalId)
        .update();
  }

  private UUID createUser() {
    return jdbc.sql(
            """
            INSERT INTO users (email, password_hash)
            VALUES ('user-' || gen_random_uuid() || '@test.dev', 'not-a-real-hash')
            RETURNING id
            """)
        .query(UUID.class)
        .single();
  }
}
