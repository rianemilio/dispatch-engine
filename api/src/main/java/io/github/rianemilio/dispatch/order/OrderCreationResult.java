package io.github.rianemilio.dispatch.order;

public sealed interface OrderCreationResult {

  record Created(OrderView order) implements OrderCreationResult {}

  /** The same client repeated the same request: the current state, with no side effects. */
  record Existing(OrderView order) implements OrderCreationResult {}

  /** The same request id arrived with a different body. */
  record Conflict() implements OrderCreationResult {}
}
