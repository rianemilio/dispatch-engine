package io.github.rianemilio.dispatch.wave;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.rianemilio.dispatch.PostgresTestConfig;
import io.github.rianemilio.dispatch.accept.AcceptResult.Accepted;
import io.github.rianemilio.dispatch.accept.AcceptService;
import io.github.rianemilio.dispatch.order.OrderCreationResult.Created;
import io.github.rianemilio.dispatch.order.OrderCreationService;
import io.github.rianemilio.dispatch.order.OrderRequest;
import io.github.rianemilio.dispatch.support.Reconciliation;
import io.github.rianemilio.dispatch.support.TestData;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Calls the handlers directly, the way the tasks do. Orders are created through the service, so
 * their own tasks are due 15 s and 2 min ahead and the background scheduler never runs them here.
 */
@SpringBootTest
@Import(PostgresTestConfig.class)
class DispatchHandlersTest {

  private static final double LAT = -23.5505;
  private static final double LON = -46.6333;

  @Autowired OrderCreationService creation;
  @Autowired AcceptService accept;
  @Autowired NextWaveHandler nextWave;
  @Autowired OrderExpiryHandler expiry;
  @Autowired DispatchScheduler scheduler;
  @Autowired JdbcClient jdbc;

  private TestData data;
  private List<Long> nearestFirst;

  @BeforeEach
  void cleanDatabase() {
    data = new TestData(jdbc);
    data.reset();
    nearestFirst = new ArrayList<>();
    for (int i = 1; i <= 5; i++) {
      long professional = data.createProfessional(true, 1);
      data.setLocation(professional, LAT + i * 0.001, LON);
      nearestFirst.add(professional);
    }
  }

  @Test
  void nextWaveOffersTheFollowingProfessionalsAndExpiresThePreviousOffers() {
    UUID order = createOrder();

    assertThat(nextWave.handle(order, 1, scheduler)).isTrue();

    assertThat(waveOf(order)).isEqualTo(2);
    assertThat(offerProfessionals(order, "pending"))
        .containsExactlyInAnyOrderElementsOf(nearestFirst.subList(3, 5));
    assertThat(offerProfessionals(order, "expired"))
        .containsExactlyInAnyOrderElementsOf(nearestFirst.subList(0, 3));
    assertThat(eventTypesOf(order).subList(5, 10))
        .containsExactly(
            "offer_sent", "offer_sent", "offer_expired", "offer_expired", "offer_expired");
    assertThat(nextWaveInstances()).contains(order + ":2");
    Reconciliation.assertHold(jdbc);
  }

  @Test
  void aStaleNextWaveTaskChangesNothing() {
    UUID order = createOrder();
    nextWave.handle(order, 1, scheduler);
    long events = eventTypesOf(order).size();

    assertThat(nextWave.handle(order, 1, scheduler)).isFalse();

    assertThat(waveOf(order)).isEqualTo(2);
    assertThat(eventTypesOf(order)).hasSize((int) events);
  }

  @Test
  void nextWaveLeavesAnAssignedOrderAlone() {
    UUID order = createOrder();
    assertThat(accept.accept(order, nearestFirst.getFirst())).isInstanceOf(Accepted.class);

    assertThat(nextWave.handle(order, 1, scheduler)).isFalse();

    assertThat(waveOf(order)).isEqualTo(1);
    assertThat(offerProfessionals(order, "invalidated")).hasSize(2);
    assertThat(nextWaveInstances()).doesNotContain(order + ":2");
  }

  @Test
  void nextWaveDoesNothingOnceTheDeadlinePassed() {
    UUID order = createOrder();
    setDeadline(order, "-1 second");

    assertThat(nextWave.handle(order, 1, scheduler)).isFalse();

    assertThat(waveOf(order)).isEqualTo(1);
    assertThat(offerProfessionals(order, "pending")).hasSize(3);
  }

  @Test
  void noFurtherWaveIsScheduledPastTheDeadline() {
    UUID order = createOrder();
    setDeadline(order, "5 seconds"); // shorter than the 15 s wave timeout

    assertThat(nextWave.handle(order, 1, scheduler)).isTrue();

    assertThat(waveOf(order)).isEqualTo(2);
    assertThat(nextWaveInstances()).containsExactly(order + ":1");
  }

  @Test
  void expiryEndsAnOfferedOrderAndItsPendingOffers() {
    UUID order = createOrder();
    setDeadline(order, "-1 second");

    assertThat(expiry.handle(order)).isTrue();

    assertThat(statusOf(order)).isEqualTo("expired");
    assertThat(offerProfessionals(order, "pending")).isEmpty();
    assertThat(offerProfessionals(order, "expired")).hasSize(3);
    assertThat(eventTypesOf(order).subList(5, 9))
        .containsExactly("order_status_changed", "offer_expired", "offer_expired", "offer_expired");
    Reconciliation.assertHold(jdbc);
  }

  @Test
  void expiryDoesNothingBeforeTheDeadline() {
    UUID order = createOrder();

    assertThat(expiry.handle(order)).isFalse();

    assertThat(statusOf(order)).isEqualTo("offered");
    assertThat(offerProfessionals(order, "pending")).hasSize(3);
  }

  @Test
  void expiryLeavesAnAssignedOrderAlone() {
    UUID order = createOrder();
    accept.accept(order, nearestFirst.getFirst());
    setDeadline(order, "-1 second");

    assertThat(expiry.handle(order)).isFalse();

    assertThat(statusOf(order)).isEqualTo("assigned");
    Reconciliation.assertHold(jdbc);
  }

  private UUID createOrder() {
    var result =
        creation.createOrGet(data.createClient(), UUID.randomUUID(), new OrderRequest(LAT, LON));
    return ((Created) result).order().id();
  }

  private void setDeadline(UUID order, String fromNow) {
    jdbc.sql("UPDATE orders SET expires_at = now() + CAST(:delta AS interval) WHERE id = :id")
        .param("delta", fromNow)
        .param("id", order)
        .update();
  }

  private String statusOf(UUID order) {
    return jdbc.sql("SELECT status FROM orders WHERE id = :id")
        .param("id", order)
        .query(String.class)
        .single();
  }

  private int waveOf(UUID order) {
    return jdbc.sql("SELECT wave FROM orders WHERE id = :id")
        .param("id", order)
        .query(Integer.class)
        .single();
  }

  private List<Long> offerProfessionals(UUID order, String status) {
    return jdbc.sql("SELECT professional_id FROM offers WHERE order_id = :id AND status = :status")
        .param("id", order)
        .param("status", status)
        .query((rs, row) -> rs.getLong(1))
        .list();
  }

  private List<String> eventTypesOf(UUID order) {
    return jdbc.sql("SELECT type FROM domain_events WHERE order_id = :id ORDER BY id")
        .param("id", order)
        .query((rs, row) -> rs.getString(1))
        .list();
  }

  private List<String> nextWaveInstances() {
    return jdbc.sql("SELECT task_instance FROM scheduled_tasks WHERE task_name = 'next-wave'")
        .query((rs, row) -> rs.getString(1))
        .list();
  }
}
