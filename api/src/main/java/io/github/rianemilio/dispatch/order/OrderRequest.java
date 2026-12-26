package io.github.rianemilio.dispatch.order;

/** The body of PUT /orders/{uuid}. */
public record OrderRequest(double pickupLat, double pickupLon) {}
