package io.github.rianemilio.dispatch.wave;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.rianemilio.dispatch.PostgresTestConfig;
import io.github.rianemilio.dispatch.accept.AcceptResult;
import io.github.rianemilio.dispatch.accept.AcceptResult.Accepted;
import io.github.rianemilio.dispatch.accept.AcceptResult.Reason;
import io.github.rianemilio.dispatch.accept.AcceptResult.Rejected;
import io.github.rianemilio.dispatch.accept.AcceptService;
import io.github.rianemilio.dispatch.order.OrderCreationResult.Created;
import io.github.rianemilio.dispatch.order.OrderCreationService;
import io.github.rianemilio.dispatch.order.OrderRequest;
import io.github.rianemilio.dispatch.support.ConcurrentRunner;
import io.github.rianemilio.dispatch.support.Invariants;
import io.github.rianemilio.dispatch.support.Reconciliation;
import io.github.rianemilio.dispatch.support.TestData;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The dispatch tasks racing an accept: whatever the interleaving, at most one of them wins. */
@SpringBootTest
@Import(PostgresTestConfig.class)
class DispatchRaceTest {

  private static final double LAT = -23.5505;
  private static final double LON = -46.6333;

  @Autowired OrderCreationService creation;
  @Autowired AcceptService accept;
  @Autowired NextWaveHandler nextWave;
  @Autowired OrderExpiryHandler expiry;
  @Autowired DispatchScheduler scheduler;
  @Autowired JdbcClient jdbc;

  private List<Long> nearestFirst;
  private UUID order;

  @BeforeEach
  void createAnOfferedOrder() {
    var data = new TestData(jdbc);
    data.reset();
    nearestFirst = new ArrayList<>();
    for (int i = 1; i <= 5; i++) {
      long professional = data.createProfessional(true, 1);
      data.setLocation(professional, LAT + i * 0.001, LON);
      nearestFirst.add(professional);
    }
    var created =
        creation.createOrGet(data.createClient(), UUID.randomUUID(), new OrderRequest(LAT, LON));
    order = ((Created) created).order().id();
  }

  @RepeatedTest(10)
  void afterTheDeadlineExpiryAlwaysBeatsEveryAccept() throws Exception {
    setDeadline(Instant.now().minusSeconds(1));
    List<Callable<Object>> tasks = new ArrayList<>();
    tasks.add(jittered(() -> expiry.handle(order)));
    for (long professional : nearestFirst.subList(0, 3)) {
      tasks.add(jittered(() -> accept.accept(order, professional)));
    }

    List<Object> results = ConcurrentRunner.runTogether(tasks);

    assertThat(results.getFirst()).isEqualTo(true);
    assertThat(results.subList(1, 4)).containsOnly(new Rejected(Reason.ORDER_UNAVAILABLE));
    assertThat(statusOf()).isEqualTo("expired");
    assertThat(offersWithStatus("expired")).isEqualTo(3);
    assertConsistent();
  }

  @RepeatedTest(20)
  void atTheDeadlineAcceptAndExpiryNeverBothWin() throws Exception {
    setDeadline(Instant.now().plusMillis(5));
    long professional = nearestFirst.getFirst();

    List<Object> results =
        ConcurrentRunner.runTogether(
            List.of(
                jittered(() -> accept.accept(order, professional)),
                jittered(() -> expiry.handle(order))));

    boolean accepted = results.get(0) instanceof Accepted;
    boolean expired = results.get(1).equals(true);
    assertThat(accepted && expired).as("both won").isFalse();
    // Neither may win: the expiry ran just before the deadline and the accept just after it.
    // The order then waits, offered, for the next run of the expiry task.
    String expected = accepted ? "assigned" : expired ? "expired" : "offered";
    assertThat(statusOf()).isEqualTo(expected);
    assertConsistent();
  }

  @RepeatedTest(10)
  void acceptAndNextWaveExactlyOneTakesEffect() throws Exception {
    long professional = nearestFirst.getFirst();

    List<Object> results =
        ConcurrentRunner.runTogether(
            List.of(
                jittered(() -> accept.accept(order, professional)),
                jittered(() -> nextWave.handle(order, 1, scheduler))));

    AcceptResult acceptResult = (AcceptResult) results.get(0);
    boolean waveSent = results.get(1).equals(true);
    if (waveSent) {
      // The wave expired the offer first, so the accept found it no longer pending.
      assertThat(acceptResult).isEqualTo(new Rejected(Reason.OFFER_NOT_PENDING));
      assertThat(statusOf()).isEqualTo("offered");
      assertThat(waveOf()).isEqualTo(2);
    } else {
      assertThat(acceptResult).isEqualTo(new Accepted(order, professional));
      assertThat(statusOf()).isEqualTo("assigned");
      assertThat(waveOf()).isEqualTo(1);
    }
    assertThat(offersWithStatus("pending")).isEqualTo(waveSent ? 2 : 0);
    assertConsistent();
  }

  /**
   * Released together, the calls tend to reach the order lock in the same order every time; a
   * random head start of up to 5 ms makes the repetitions cover both orders.
   */
  private static Callable<Object> jittered(Callable<Object> call) {
    return () -> {
      Thread.sleep(ThreadLocalRandom.current().nextLong(6));
      return call.call();
    };
  }

  private void assertConsistent() {
    Invariants.assertHold(jdbc);
    Reconciliation.assertHold(jdbc);
  }

  private void setDeadline(Instant at) {
    jdbc.sql("UPDATE orders SET expires_at = :at WHERE id = :id")
        .param("at", OffsetDateTime.ofInstant(at, ZoneOffset.UTC))
        .param("id", order)
        .update();
  }

  private String statusOf() {
    return jdbc.sql("SELECT status FROM orders WHERE id = :id")
        .param("id", order)
        .query(String.class)
        .single();
  }

  private int waveOf() {
    return jdbc.sql("SELECT wave FROM orders WHERE id = :id")
        .param("id", order)
        .query(Integer.class)
        .single();
  }

  private long offersWithStatus(String status) {
    return jdbc.sql("SELECT count(*) FROM offers WHERE order_id = :id AND status = :status")
        .param("id", order)
        .param("status", status)
        .query(Long.class)
        .single();
  }
}
