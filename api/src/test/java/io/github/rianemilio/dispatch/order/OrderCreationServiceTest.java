package io.github.rianemilio.dispatch.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import io.github.rianemilio.dispatch.PostgresTestConfig;
import io.github.rianemilio.dispatch.order.OrderCreationResult.Conflict;
import io.github.rianemilio.dispatch.order.OrderCreationResult.Created;
import io.github.rianemilio.dispatch.order.OrderCreationResult.Existing;
import io.github.rianemilio.dispatch.support.ConcurrentRunner;
import io.github.rianemilio.dispatch.support.Reconciliation;
import io.github.rianemilio.dispatch.support.TestData;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

@SpringBootTest
@Import(PostgresTestConfig.class)
class OrderCreationServiceTest {

  private static final double LAT = -23.5505;
  private static final double LON = -46.6333;
  private static final OrderRequest PICKUP = new OrderRequest(LAT, LON);
  private static final int CONTENDERS = 10;

  private record ScheduledTask(String instance, Instant at) {}

  @Autowired OrderCreationService service;
  @Autowired JdbcClient jdbc;

  private TestData data;

  @BeforeEach
  void cleanDatabase() {
    data = new TestData(jdbc);
    data.reset();
  }

  @Test
  void createsAnOfferedOrderAndSendsTheFirstWave() {
    long client = data.createClient();
    List<Long> nearestFirst = new ArrayList<>();
    for (int i = 1; i <= 5; i++) {
      nearestFirst.add(professionalAt(LAT + i * 0.001, LON));
    }

    UUID order = created(service.createOrGet(client, UUID.randomUUID(), PICKUP)).id();
    assertThat(statusOf(order)).isEqualTo("offered");
    assertThat(pendingOfferProfessionals(order))
        .containsExactlyInAnyOrderElementsOf(nearestFirst.subList(0, 3)); // default wave size
    assertThat(eventTypesOf(order))
        .containsExactly(
            "order_created", "order_status_changed", "offer_sent", "offer_sent", "offer_sent");
    Reconciliation.assertHold(jdbc);
  }

  @Test
  void schedulesTheNextWaveAndTheExpiryInTheSameTransaction() {
    Instant before = Instant.now();

    OrderView order = created(service.createOrGet(data.createClient(), UUID.randomUUID(), PICKUP));

    Map<String, ScheduledTask> tasks = scheduledTasks();
    assertThat(tasks).containsOnlyKeys("next-wave", "expire-order");
    ScheduledTask nextWave = Objects.requireNonNull(tasks.get("next-wave"));
    ScheduledTask expiry = Objects.requireNonNull(tasks.get("expire-order"));
    assertThat(nextWave.instance()).isEqualTo(order.id() + ":1");
    assertThat(nextWave.at()).isBetween(before.plusSeconds(15), Instant.now().plusSeconds(15));
    assertThat(expiry.instance()).isEqualTo(order.id().toString());
    assertThat(expiry.at()).isCloseTo(order.expiresAt(), within(1, ChronoUnit.MILLIS));
  }

  @Test
  void repeatingTheSameRequestReturnsTheCurrentStateWithoutSideEffects() {
    long client = data.createClient();
    professionalAt(LAT + 0.001, LON);
    UUID request = UUID.randomUUID();
    OrderView first = created(service.createOrGet(client, request, PICKUP));
    Map<String, Long> countsAfterFirst = rowCounts();

    var second = service.createOrGet(client, request, PICKUP);

    assertThat(second).isEqualTo(new Existing(first));
    assertThat(rowCounts()).isEqualTo(countsAfterFirst);
  }

  @Test
  void theSameRequestWithADifferentBodyIsAConflict() {
    long client = data.createClient();
    UUID request = UUID.randomUUID();
    service.createOrGet(client, request, PICKUP);
    Map<String, Long> countsAfterFirst = rowCounts();

    var second = service.createOrGet(client, request, new OrderRequest(LAT, LON + 0.01));

    assertThat(second).isInstanceOf(Conflict.class);
    assertThat(rowCounts()).isEqualTo(countsAfterFirst);
  }

  @Test
  void aRequestIdIsScopedToItsClient() {
    UUID request = UUID.randomUUID();
    OrderView ofA = created(service.createOrGet(data.createClient(), request, PICKUP));

    OrderView ofB =
        created(service.createOrGet(data.createClient(), request, new OrderRequest(LAT, LON + 1)));

    assertThat(ofB.id()).isNotEqualTo(ofA.id());
    assertThat(ofB.pickupLon()).isEqualTo(LON + 1);
    assertThat(statusOf(ofA.id())).isEqualTo("offered");
    assertThat(eventTypesOf(ofA.id())).containsExactly("order_created", "order_status_changed");
  }

  @RepeatedTest(5)
  void concurrentRequestsWithTheSameIdCreateASingleOrder() throws Exception {
    long client = data.createClient();
    for (int i = 1; i <= 5; i++) {
      professionalAt(LAT + i * 0.001, LON);
    }
    UUID request = UUID.randomUUID();

    List<OrderCreationResult> results =
        ConcurrentRunner.runTogether(
            Collections.nCopies(
                CONTENDERS,
                (Callable<OrderCreationResult>)
                    () -> service.createOrGet(client, request, PICKUP)));

    assertThat(results.stream().filter(Created.class::isInstance)).hasSize(1);
    assertThat(results.stream().filter(Existing.class::isInstance)).hasSize(CONTENDERS - 1);
    assertThat(rowCounts())
        .containsEntry("orders", 1L)
        .containsEntry("offers", 3L)
        .containsEntry("scheduled_tasks", 2L);
    Reconciliation.assertHold(jdbc);
  }

  @Test
  void noCandidatesStillLeavesTheOrderOfferedWithItsTasksScheduled() {
    OrderView order = created(service.createOrGet(data.createClient(), UUID.randomUUID(), PICKUP));

    assertThat(order.status()).isEqualTo("offered");
    assertThat(order.wave()).isEqualTo(1);
    assertThat(pendingOfferProfessionals(order.id())).isEmpty();
    assertThat(scheduledTasks()).containsOnlyKeys("next-wave", "expire-order");
  }

  private static OrderView created(OrderCreationResult result) {
    assertThat(result).isInstanceOf(Created.class);
    return ((Created) result).order();
  }

  private Map<String, ScheduledTask> scheduledTasks() {
    return jdbc
        .sql("SELECT task_name, task_instance, execution_time FROM scheduled_tasks")
        .query((rs, row) ->
            Map.entry(
                rs.getString(1),
                new ScheduledTask(
                    rs.getString(2), rs.getObject(3, OffsetDateTime.class).toInstant())))
        .list()
        .stream()
        .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
  }

  private Map<String, Long> rowCounts() {
    return Map.of(
        "orders", count("orders"),
        "offers", count("offers"),
        "domain_events", count("domain_events"),
        "scheduled_tasks", count("scheduled_tasks"));
  }

  private long count(String table) {
    return jdbc.sql("SELECT count(*) FROM " + table).query(Long.class).single();
  }

  private long professionalAt(double lat, double lon) {
    long professional = data.createProfessional(true, 1);
    data.setLocation(professional, lat, lon);
    return professional;
  }

  private String statusOf(UUID order) {
    return jdbc.sql("SELECT status FROM orders WHERE id = :id")
        .param("id", order)
        .query((rs, row) -> rs.getString(1))
        .single();
  }

  private List<Long> pendingOfferProfessionals(UUID order) {
    return jdbc.sql(
            "SELECT professional_id FROM offers WHERE order_id = :id AND status = 'pending'")
        .param("id", order)
        .query((rs, row) -> rs.getLong(1))
        .list();
  }

  private List<String> eventTypesOf(UUID order) {
    return jdbc.sql("SELECT type FROM domain_events WHERE order_id = :id ORDER BY id")
        .param("id", order)
        .query((rs, row) -> rs.getString(1))
        .list();
  }
}
