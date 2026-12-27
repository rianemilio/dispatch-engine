package io.github.rianemilio.dispatch.event;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.rianemilio.dispatch.PostgresTestConfig;
import io.github.rianemilio.dispatch.support.TestData;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@Import(PostgresTestConfig.class)
class EventRepositoryTest {

  @Autowired EventRepository events;
  @Autowired JdbcClient jdbc;
  @Autowired TransactionTemplate tx;

  private TestData data;
  private UUID order;

  @BeforeEach
  void createOrder() {
    data = new TestData(jdbc);
    data.reset();
    order = data.createOfferedOrder(data.createClient());
  }

  @Test
  void appendStoresTypeProfessionalAndPayload() {
    long professional = data.createProfessional(true, 1);

    long id =
        events.append(
            order,
            EventType.ORDER_STATUS_CHANGED,
            professional,
            Map.of("from", "offered", "to", "assigned"));

    var row =
        jdbc.sql(
                "SELECT type, professional_id, payload ->> 'to' AS to_status FROM domain_events WHERE id = :id")
            .param("id", id)
            .query((rs, n) ->
                rs.getString("type")
                    + "/"
                    + rs.getLong("professional_id")
                    + "/"
                    + rs.getString("to_status"))
            .single();
    assertThat(row).isEqualTo("order_status_changed/" + professional + "/assigned");
  }

  @Test
  void professionalIsOptionalAndTheDatabaseRecordsTheWritingTransaction() {
    long id = events.append(order, EventType.ORDER_CREATED, null, Map.of());

    Boolean hasTxId =
        jdbc.sql(
                "SELECT tx_id IS NOT NULL AND professional_id IS NULL FROM domain_events WHERE id = :id")
            .param("id", id)
            .query(Boolean.class)
            .single();
    assertThat(hasTxId).isTrue();
  }

  @Test
  void eventRollsBackWithTheTransaction() {
    tx.executeWithoutResult(status -> {
      events.append(order, EventType.OFFER_SENT, null, Map.of());
      status.setRollbackOnly();
    });

    assertThat(jdbc.sql("SELECT count(*) FROM domain_events").query(Long.class).single()).isZero();
  }

  /** A type missing from the CHECK would only fail at runtime, on the first event of that type. */
  @Test
  void everyEventTypeIsAllowedByTheTableCheckAndNothingElse() {
    String check =
        jdbc.sql(
                """
                SELECT pg_get_constraintdef(oid) FROM pg_constraint
                 WHERE conrelid = 'domain_events'::regclass AND contype = 'c'
                   AND pg_get_constraintdef(oid) LIKE '%type%'
                """)
            .query(String.class)
            .single();
    Set<String> allowed =
        Pattern.compile("'([a-z_]+)'")
            .matcher(check)
            .results()
            .map(match -> match.group(1))
            .collect(Collectors.toSet());

    assertThat(allowed)
        .containsExactlyInAnyOrderElementsOf(
            Arrays.stream(EventType.values()).map(EventType::dbValue).toList());
  }
}
