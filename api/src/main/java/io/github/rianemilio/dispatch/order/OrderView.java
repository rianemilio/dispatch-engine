package io.github.rianemilio.dispatch.order;

import java.time.Instant;
import java.util.UUID;

public record OrderView(
    UUID id, String status, double pickupLat, double pickupLon, int wave, Instant expiresAt) {}
