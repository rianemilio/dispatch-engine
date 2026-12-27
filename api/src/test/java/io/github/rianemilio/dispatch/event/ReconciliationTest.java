package io.github.rianemilio.dispatch.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.rianemilio.dispatch.PostgresTestConfig;
import io.github.rianemilio.dispatch.accept.AcceptResult.Accepted;
import io.github.rianemilio.dispatch.accept.AcceptService;
import io.github.rianemilio.dispatch.support.Reconciliation;
import io.github.rianemilio.dispatch.support.TestData;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

@SpringBootTest
@Import(PostgresTestConfig.class)
class ReconciliationTest {
  @Autowired AcceptService accept;
  @Autowired EventRepository events;
  @Autowired JdbcClient jdbc;

  private UUID order;
  private long professional;

  @BeforeEach
  void acceptOneOrderForReal() {
    var data = new TestData(jdbc);
    data.reset();
    professional = data.createProfessional(true, 1);
    order = data.createOfferedOrder(data.createClient());
    data.createPendingOffer(order, professional);

    assertThat(accept.accept(order, professional)).isInstanceOf(Accepted.class);
  }

  @Test
  void consistentOrderPasses() {
    assertThatCode(() -> Reconciliation.assertHold(jdbc)).doesNotThrowAnyException();
  }

  @Test
  void statusChangedWithoutEventIsDetected() {
    setStatus("in_progress");

    assertDetected("replay vs state");
  }

  @Test
  void brokenChainIsDetected() {
    // The final status matches the state, so only the chain check can catch this:
    // the new event claims to start from "offered" when the order was "assigned".
    setStatus("completed");
    events.append(
        order,
        EventType.ORDER_STATUS_CHANGED,
        professional,
        Map.of("from", "offered", "to", "completed"));

    assertDetected("broken chain");
  }

  @Test
  void createdOrderWhoseHistoryDoesNotStartAtCreatedIsDetected() {
    // The fixture order went straight to offered; claiming it was created makes the first step,
    // offered to assigned, start from the wrong status.
    events.append(order, EventType.ORDER_CREATED, null, Map.of());

    assertDetected("broken chain");
  }

  @Test
  void duplicateAcceptEventIsDetected() {
    events.append(order, EventType.OFFER_ACCEPTED, professional, Map.of());

    assertDetected("do not match their owner");
  }

  private void setStatus(String status) {
    jdbc.sql("UPDATE orders SET status = :status WHERE id = :id")
        .param("status", status)
        .param("id", order)
        .update();
  }

  /** Checks the failure message too, so each case proves the intended check fired. */
  private void assertDetected(String expectedMessagePart) {
    assertThatThrownBy(() -> Reconciliation.assertHold(jdbc))
        .isInstanceOf(AssertionError.class)
        .hasMessageContaining(expectedMessagePart);
  }
}
