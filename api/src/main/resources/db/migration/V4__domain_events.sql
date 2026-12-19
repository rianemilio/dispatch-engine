CREATE TABLE domain_events (
  id              bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  -- Transaction that wrote the event. Replay only serves events below the snapshot
  -- horizon, so a reader never skips a lower id that commits later.
  tx_id           xid8        NOT NULL DEFAULT pg_current_xact_id(),
  order_id        uuid        NOT NULL REFERENCES orders (id),
  type            text        NOT NULL CHECK (type IN (
                    'order_created', 'order_status_changed',
                    'offer_sent', 'offer_accepted', 'offer_declined',
                    'offer_expired', 'offer_invalidated', 'offer_withdrawn')),
  professional_id bigint      REFERENCES professional_profiles (id),
  payload         jsonb       NOT NULL DEFAULT '{}',
  created_at      timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX domain_events_order_idx ON domain_events (order_id, id);
