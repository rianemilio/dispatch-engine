package io.github.rianemilio.dispatch.ranking;

/** A professional eligible for an order, with the straight-line distance to the pickup point. */
public record Candidate(long professionalId, double distanceMeters) {}
