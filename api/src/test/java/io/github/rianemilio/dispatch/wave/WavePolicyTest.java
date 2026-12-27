package io.github.rianemilio.dispatch.wave;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.rianemilio.dispatch.DispatchProperties;
import io.github.rianemilio.dispatch.PostgresTestConfig;
import io.github.rianemilio.dispatch.event.EventRepository;
import io.github.rianemilio.dispatch.offer.OfferRepository;
import io.github.rianemilio.dispatch.ranking.CandidateRepository;
import io.github.rianemilio.dispatch.support.TestData;
import java.time.Duration;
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
 * The three policies of the experiment are one mechanism with different sizes. The dispatcher is
 * built per policy instead of starting a Spring context per size: every context runs its own
 * scheduler on the shared database, with its own policy.
 */
@SpringBootTest
@Import(PostgresTestConfig.class)
class WavePolicyTest {

  private static final double LAT = -23.5505;
  private static final double LON = -46.6333;

  @Autowired CandidateRepository candidates;
  @Autowired OfferRepository offers;
  @Autowired EventRepository events;
  @Autowired JdbcClient jdbc;

  private List<Long> nearestFirst;
  private UUID order;

  @BeforeEach
  void fourProfessionalsInRangeAndOneOutside() {
    var data = new TestData(jdbc);
    data.reset();
    nearestFirst = new ArrayList<>();
    for (int i = 1; i <= 4; i++) {
      long professional = data.createProfessional(true, 1);
      data.setLocation(professional, LAT + i * 0.001, LON);
      nearestFirst.add(professional);
    }
    data.setLocation(data.createProfessional(true, 1), LAT + 1, LON); // about 111 km away
    order = data.createOfferedOrderAt(data.createClient(), LAT, LON);
  }

  @Test
  void sizeOneOffersTheNearestProfessionalPerWave() {
    WaveDispatcher sequential = dispatcherOfSize(1);

    assertThat(sequential.sendWave(order, 1)).isEqualTo(1);
    assertThat(sequential.sendWave(order, 2)).isEqualTo(1);

    assertThat(offeredInWave(1)).containsExactly(nearestFirst.get(0));
    assertThat(offeredInWave(2)).containsExactly(nearestFirst.get(1));
  }

  @Test
  void sizeNOffersTheNNearestNotYetOffered() {
    WaveDispatcher waves = dispatcherOfSize(2);

    waves.sendWave(order, 1);
    waves.sendWave(order, 2);

    assertThat(offeredInWave(1)).containsExactlyInAnyOrderElementsOf(nearestFirst.subList(0, 2));
    assertThat(offeredInWave(2)).containsExactlyInAnyOrderElementsOf(nearestFirst.subList(2, 4));
  }

  @Test
  void sizeZeroBroadcastsToEveryoneInRangeAtOnce() {
    WaveDispatcher broadcast = dispatcherOfSize(0);

    assertThat(broadcast.sendWave(order, 1)).isEqualTo(4);
    assertThat(broadcast.sendWave(order, 2)).isZero();

    assertThat(offeredInWave(1)).containsExactlyInAnyOrderElementsOf(nearestFirst);
  }

  private WaveDispatcher dispatcherOfSize(int size) {
    var policy = new DispatchProperties(size, Duration.ofSeconds(15), Duration.ofMinutes(2), 5000);
    return new WaveDispatcher(candidates, offers, events, policy);
  }

  private List<Long> offeredInWave(int wave) {
    return jdbc.sql("SELECT professional_id FROM offers WHERE order_id = :id AND wave = :wave")
        .param("id", order)
        .param("wave", wave)
        .query((rs, row) -> rs.getLong(1))
        .list();
  }
}
