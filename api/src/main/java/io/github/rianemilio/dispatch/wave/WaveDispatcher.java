package io.github.rianemilio.dispatch.wave;

import io.github.rianemilio.dispatch.DispatchProperties;
import io.github.rianemilio.dispatch.event.EventRepository;
import io.github.rianemilio.dispatch.event.EventType;
import io.github.rianemilio.dispatch.offer.OfferRepository;
import io.github.rianemilio.dispatch.ranking.Candidate;
import io.github.rianemilio.dispatch.ranking.CandidateRepository;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Sends one wave of offers. It must run inside the caller's transaction, with the order row already
 * locked: the professionals are locked after it, which keeps the lock order (order, professional).
 */
@Component
public class WaveDispatcher {

  private final CandidateRepository candidates;
  private final OfferRepository offers;
  private final EventRepository events;
  private final DispatchProperties properties;

  WaveDispatcher(
      CandidateRepository candidates,
      OfferRepository offers,
      EventRepository events,
      DispatchProperties properties) {
    this.candidates = candidates;
    this.offers = offers;
    this.events = events;
    this.properties = properties;
  }

  /** Returns how many offers were sent; zero is fine, a later wave may find someone. */
  public int sendWave(UUID orderId, int wave) {
    List<Long> ranked =
        candidates.rank(orderId, properties.radiusMeters(), properties.waveLimit()).stream()
            .map(Candidate::professionalId)
            .toList();
    List<Long> eligible = candidates.lockStillEligible(ranked);
    for (long professionalId : eligible) {
      offers.insertPending(orderId, professionalId, wave);
      events.append(orderId, EventType.OFFER_SENT, professionalId, Map.of("wave", wave));
    }
    return eligible.size();
  }
}
