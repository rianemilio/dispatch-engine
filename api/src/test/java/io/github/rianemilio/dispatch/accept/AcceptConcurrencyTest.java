package io.github.rianemilio.dispatch.accept;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.rianemilio.dispatch.PostgresTestConfig;
import io.github.rianemilio.dispatch.accept.AcceptResult.Accepted;
import io.github.rianemilio.dispatch.accept.AcceptResult.Reason;
import io.github.rianemilio.dispatch.accept.AcceptResult.Rejected;
import io.github.rianemilio.dispatch.support.ConcurrentRunner;
import io.github.rianemilio.dispatch.support.Invariants;
import io.github.rianemilio.dispatch.support.Reconciliation;
import io.github.rianemilio.dispatch.support.TestData;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@Import(PostgresTestConfig.class)
class AcceptConcurrencyTest {

  private static final int CONTENDERS = 20;

  @Autowired AcceptService accept;
  @Autowired JdbcClient jdbc;
  @Autowired TransactionTemplate tx;

  private TestData data;

  @BeforeEach
  void cleanDatabase() {
    data = new TestData(jdbc);
    data.reset();
  }

  @RepeatedTest(10)
  void manyProfessionalsRaceForOneOrder_exactlyOneWins() throws Exception {
    UUID order = data.createOfferedOrder(data.createClient());
    List<Long> professionals = new ArrayList<>();
    for (int i = 0; i < CONTENDERS; i++) {
      long professional = data.createProfessional(true, 1);
      data.createPendingOffer(order, professional);
      professionals.add(professional);
    }

    List<AcceptResult> results =
        ConcurrentRunner.runTogether(
            professionals.stream()
                .map(p -> (Callable<AcceptResult>) () -> accept.accept(order, p))
                .toList());

    List<Accepted> winners =
        results.stream().filter(Accepted.class::isInstance).map(Accepted.class::cast).toList();
    assertThat(winners).hasSize(1);
    assertThat(results.stream().filter(Rejected.class::isInstance).map(Rejected.class::cast))
        .allSatisfy(r -> assertThat(r.reason()).isEqualTo(Reason.ORDER_UNAVAILABLE))
        .hasSize(CONTENDERS - 1);
    assertThat(ownerOf(order)).isEqualTo(winners.getFirst().professionalId());
    assertThat(eventTypesOf(order).subList(0, 2))
        .containsExactly("offer_accepted", "order_status_changed");
    assertThat(eventTypesOf(order).subList(2, CONTENDERS + 1))
        .containsOnly("offer_invalidated")
        .hasSize(CONTENDERS - 1);
    assertThat(offersWithStatus("pending")).isZero();
    assertThat(offersWithStatus("invalidated")).isEqualTo(CONTENDERS - 1);
    Invariants.assertHold(jdbc);
    Reconciliation.assertHold(jdbc);
  }

  @RepeatedTest(10)
  void oneProfessionalRacesForManyOrders_capacityOneIsRespected() throws Exception {
    long professional = data.createProfessional(true, 1);
    List<UUID> orders = offeredOrdersFor(professional, CONTENDERS);

    List<AcceptResult> results = acceptAllConcurrently(orders, professional);

    assertThat(results.stream().filter(Accepted.class::isInstance)).hasSize(1);
    assertThat(results.stream().filter(Rejected.class::isInstance).map(Rejected.class::cast))
        .allSatisfy(r -> assertThat(r.reason()).isEqualTo(Reason.NO_CAPACITY));
    assertThat(offersWithStatus("pending")).isZero();
    assertThat(offersWithStatus("invalidated")).isEqualTo(CONTENDERS - 1);
    assertThat(eventsOfType("offer_accepted")).isEqualTo(1);
    assertThat(eventsOfType("offer_invalidated")).isEqualTo(CONTENDERS - 1);
    Invariants.assertHold(jdbc);
    Reconciliation.assertHold(jdbc);
  }

  @RepeatedTest(10)
  void oneProfessionalWithCapacityThree_exactlyThreeWin() throws Exception {
    long professional = data.createProfessional(true, 3);
    List<UUID> orders = offeredOrdersFor(professional, CONTENDERS);

    List<AcceptResult> results = acceptAllConcurrently(orders, professional);

    assertThat(results.stream().filter(Accepted.class::isInstance)).hasSize(3);
    assertThat(offersWithStatus("pending")).isZero();
    assertThat(eventsOfType("offer_accepted")).isEqualTo(3);
    assertThat(eventsOfType("offer_invalidated")).isEqualTo(CONTENDERS - 3);
    Invariants.assertHold(jdbc);
    Reconciliation.assertHold(jdbc);
  }

  @Test
  void acceptingTheSameOfferAgain_returnsTheSameResultWithoutWriting() {
    long professional = data.createProfessional(true, 1);
    UUID order = data.createOfferedOrder(data.createClient());
    data.createPendingOffer(order, professional);

    AcceptResult first = accept.accept(order, professional);
    AcceptResult second = accept.accept(order, professional);

    assertThat(first).isEqualTo(new Accepted(order, professional));
    assertThat(second).isEqualTo(first);
    assertThat(eventTypesOf(order)).hasSize(2);
    Invariants.assertHold(jdbc);
    Reconciliation.assertHold(jdbc);
  }

  /**
   * Each accept invalidates the other offers on its order and, at full capacity, the winner's
   * offers on other orders: here both sets cross, so the two transactions want the same two offer
   * rows. They must lock them in the same order; there is no retry here to hide a deadlock.
   */
  @RepeatedTest(20)
  void crossedAcceptsOnTwoSharedOrders_bothWin() throws Exception {
    long client = data.createClient();
    long first = data.createProfessional(true, 1);
    long second = data.createProfessional(true, 1);
    UUID x = data.createOfferedOrder(client);
    UUID y = data.createOfferedOrder(client);
    for (UUID order : List.of(x, y)) {
      data.createPendingOffer(order, first);
      data.createPendingOffer(order, second);
    }

    List<AcceptResult> results =
        ConcurrentRunner.runTogether(
            List.of(
                jittered(() -> accept.acceptOnce(x, first)),
                jittered(() -> accept.acceptOnce(y, second))));

    assertThat(results).containsExactly(new Accepted(x, first), new Accepted(y, second));
    assertThat(offersWithStatus("pending")).isZero();
    Invariants.assertHold(jdbc);
    Reconciliation.assertHold(jdbc);
  }

  /**
   * The race above rarely hits the gap between two row locks of one statement, so this one holds it
   * open. Holding the offer (y, second) stops the second accept halfway: locking in any order that
   * reaches (y, first) before (x, second) then deadlocks with the first accept every time.
   */
  @Test
  void crossedAccepts_lockTheSharedOffersInIdOrder() throws Exception {
    long client = data.createClient();
    long first = data.createProfessional(true, 1);
    long second = data.createProfessional(true, 1);
    UUID x = data.createOfferedOrder(client);
    UUID y = data.createOfferedOrder(client);
    for (UUID order : List.of(x, y)) {
      data.createPendingOffer(order, first);
      data.createPendingOffer(order, second);
    }

    List<Future<AcceptResult>> accepts = new ArrayList<>();
    try (var executor = Executors.newFixedThreadPool(2)) {
      tx.executeWithoutResult(status -> {
        lockOffer(y, second);
        accepts.add(executor.submit(() -> accept.acceptOnce(y, second)));
        awaitBlockedTransactions(1);
        accepts.add(executor.submit(() -> accept.acceptOnce(x, first)));
        awaitBlockedTransactions(2);
      });
    }

    assertThat(accepts.get(0).get()).isEqualTo(new Accepted(y, second));
    assertThat(accepts.get(1).get()).isEqualTo(new Accepted(x, first));
    Invariants.assertHold(jdbc);
    Reconciliation.assertHold(jdbc);
  }

  @Test
  void acceptingAfterTheDeadline_isRejectedWithoutWriting() {
    long professional = data.createProfessional(true, 1);
    UUID order = data.createOfferedOrder(data.createClient());
    data.createPendingOffer(order, professional);
    jdbc.sql("UPDATE orders SET expires_at = now() - interval '1 second' WHERE id = :id")
        .param("id", order)
        .update();

    AcceptResult result = accept.accept(order, professional);

    assertThat(result).isEqualTo(new Rejected(Reason.ORDER_UNAVAILABLE));
    assertThat(offersWithStatus("pending")).isEqualTo(1);
    assertThat(eventTypesOf(order)).isEmpty();
    Invariants.assertHold(jdbc);
  }

  private void lockOffer(UUID order, long professional) {
    jdbc.sql(
            """
            SELECT id FROM offers
             WHERE order_id = :order AND professional_id = :pro
               FOR UPDATE
            """)
        .param("order", order)
        .param("pro", professional)
        .query(Long.class)
        .single();
  }

  private void awaitBlockedTransactions(int count) {
    await()
        .atMost(Duration.ofSeconds(20))
        .pollInterval(Duration.ofMillis(20))
        .pollInSameThread()
        .until(() ->
            jdbc.sql("SELECT count(DISTINCT pid) FROM pg_locks WHERE NOT granted")
                    .query(Integer.class)
                    .single()
                == count);
  }

  /** A random head start of up to 5 ms, so the repetitions cover both lock orders. */
  private static Callable<AcceptResult> jittered(Callable<AcceptResult> call) {
    return () -> {
      Thread.sleep(ThreadLocalRandom.current().nextLong(6));
      return call.call();
    };
  }

  private List<UUID> offeredOrdersFor(long professional, int count) {
    long client = data.createClient();
    List<UUID> orders = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      UUID order = data.createOfferedOrder(client);
      data.createPendingOffer(order, professional);
      orders.add(order);
    }
    return orders;
  }

  private List<AcceptResult> acceptAllConcurrently(List<UUID> orders, long professional)
      throws Exception {
    return ConcurrentRunner.runTogether(
        orders.stream()
            .map(o -> (Callable<AcceptResult>) () -> accept.accept(o, professional))
            .toList());
  }

  private long ownerOf(UUID order) {
    return jdbc.sql("SELECT professional_id FROM orders WHERE id = :id")
        .param("id", order)
        .query(Long.class)
        .single();
  }

  private long offersWithStatus(String status) {
    return jdbc.sql("SELECT count(*) FROM offers WHERE status = :status")
        .param("status", status)
        .query(Long.class)
        .single();
  }

  private long eventsOfType(String type) {
    return jdbc.sql("SELECT count(*) FROM domain_events WHERE type = :type")
        .param("type", type)
        .query(Long.class)
        .single();
  }

  private List<String> eventTypesOf(UUID order) {
    return jdbc.sql("SELECT type FROM domain_events WHERE order_id = :order ORDER BY id")
        .param("order", order)
        .query((rs, row) -> rs.getString("type"))
        .list();
  }
}
