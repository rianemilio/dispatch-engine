package io.github.rianemilio.dispatch.ranking;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.rianemilio.dispatch.PostgresTestConfig;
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

@SpringBootTest
@Import(PostgresTestConfig.class)
class CandidateRepositoryTest {

  private static final double SE_LAT = -23.5505;
  private static final double SE_LON = -46.6333;

  @Autowired CandidateRepository candidates;
  @Autowired JdbcClient jdbc;

  private TestData data;

  @BeforeEach
  void cleanDatabase() {
    data = new TestData(jdbc);
    data.reset();
  }

  @Test
  void lockStillEligibleDropsProfessionalsThatLostEligibility() {
    long eligible = data.createProfessional(true, 1);
    long offline = data.createProfessional(false, 1);
    long full = data.createProfessional(true, 1);
    jdbc.sql("UPDATE professional_profiles SET active_count = 1 WHERE id = :id")
        .param("id", full)
        .update();

    assertThat(candidates.lockStillEligible(List.of(full, offline, eligible)))
        .containsExactly(eligible);
    assertThat(candidates.lockStillEligible(List.of())).isEmpty();
  }

  @Test
  void ranksNearestFirst() {
    UUID order = orderAtTheCathedral();
    long near = professionalAt(-23.5510, -46.6340); // about 90 m away
    long mid = professionalAt(-23.5600, -46.6400);
    long far = professionalAt(-23.6000, -46.7000);

    List<Candidate> ranked = candidates.rank(order, 50_000, null);

    assertThat(ranked).extracting(Candidate::professionalId).containsExactly(near, mid, far);
    assertThat(ranked.getFirst().distanceMeters()).isBetween(50.0, 150.0);
  }

  @Test
  void excludesProfessionalsOutsideTheRadius() {
    UUID order = orderAtTheCathedral();
    long oneKm = professionalAt(SE_LAT + 0.009, SE_LON);
    professionalAt(SE_LAT + 0.18, SE_LON); // about 20 km away

    assertThat(candidates.rank(order, 5_000, null))
        .extracting(Candidate::professionalId)
        .containsExactly(oneKm);
  }

  @Test
  void excludesOfflineProfessionalsAndThoseAtCapacity() {
    UUID order = orderAtTheCathedral();
    long eligible = professionalAt(SE_LAT, SE_LON);
    long offline = data.createProfessional(false, 1);
    data.setLocation(offline, SE_LAT, SE_LON);
    long full = professionalAt(SE_LAT, SE_LON);
    jdbc.sql("UPDATE professional_profiles SET active_count = capacity WHERE id = :id")
        .param("id", full)
        .update();

    assertThat(candidates.rank(order, 5_000, null))
        .extracting(Candidate::professionalId)
        .containsExactly(eligible);
  }

  @Test
  void excludesProfessionalsWhoAlreadyHaveAnOfferForTheOrder() {
    UUID order = orderAtTheCathedral();
    long pending = professionalAt(SE_LAT, SE_LON);
    long withdrawn = professionalAt(SE_LAT, SE_LON);
    long fresh = professionalAt(SE_LAT, SE_LON);
    data.createPendingOffer(order, pending);
    data.createPendingOffer(order, withdrawn);
    jdbc.sql("UPDATE offers SET status = 'withdrawn' WHERE professional_id = :id")
        .param("id", withdrawn)
        .update();

    assertThat(candidates.rank(order, 5_000, null))
        .extracting(Candidate::professionalId)
        .containsExactly(fresh);
  }

  @Test
  void excludesTheClientsOwnAccount() {
    long client = data.createClient();
    UUID order = data.createOfferedOrderAt(client, SE_LAT, SE_LON);
    long self = data.createProfessionalOnSameAccountAs(client);
    data.setLocation(self, SE_LAT, SE_LON);
    long other = professionalAt(SE_LAT, SE_LON);

    assertThat(candidates.rank(order, 5_000, null))
        .extracting(Candidate::professionalId)
        .containsExactly(other);
  }

  @Test
  void ignoresProfessionalsWithoutALocation() {
    UUID order = orderAtTheCathedral();
    data.createProfessional(true, 1); // never located
    long located = professionalAt(SE_LAT, SE_LON);

    assertThat(candidates.rank(order, 5_000, null))
        .extracting(Candidate::professionalId)
        .containsExactly(located);
  }

  @Test
  void limitCapsTheResultAndNullMeansEveryone() {
    UUID order = orderAtTheCathedral();
    List<Long> nearestFirst = new ArrayList<>();
    for (int i = 1; i <= 5; i++) {
      nearestFirst.add(professionalAt(SE_LAT + i * 0.001, SE_LON));
    }

    assertThat(candidates.rank(order, 10_000, 2))
        .extracting(Candidate::professionalId)
        .containsExactlyElementsOf(nearestFirst.subList(0, 2));
    assertThat(candidates.rank(order, 10_000, null))
        .extracting(Candidate::professionalId)
        .containsExactlyElementsOf(nearestFirst);
  }

  private UUID orderAtTheCathedral() {
    return data.createOfferedOrderAt(data.createClient(), SE_LAT, SE_LON);
  }

  private long professionalAt(double lat, double lon) {
    long professional = data.createProfessional(true, 1);
    data.setLocation(professional, lat, lon);
    return professional;
  }
}
