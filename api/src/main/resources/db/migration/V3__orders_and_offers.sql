CREATE TABLE orders (
  id                uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  client_id         bigint      NOT NULL REFERENCES client_profiles (id),
  client_request_id uuid        NOT NULL,   -- the uuid in PUT /orders/{uuid}
  status            text        NOT NULL DEFAULT 'created' CHECK (status IN
                      ('created','offered','assigned','en_route','in_progress',
                       'completed','cancelled','expired')),
  professional_id   bigint      REFERENCES professional_profiles (id),  -- the single owner
  pickup_lat        double precision NOT NULL CHECK (pickup_lat BETWEEN -90 AND 90),
  pickup_lon        double precision NOT NULL CHECK (pickup_lon BETWEEN -180 AND 180),
  wave              integer     NOT NULL DEFAULT 0,
  created_at        timestamptz NOT NULL DEFAULT now(),
  expires_at        timestamptz NOT NULL,
  updated_at        timestamptz NOT NULL DEFAULT now(),
  -- The request uuid is scoped to its owner: another user's uuid can never reach this row.
  UNIQUE (client_id, client_request_id),
  -- An order has an owner exactly when it is being executed or was completed.
  CONSTRAINT owner_matches_status CHECK (
    (status IN ('assigned','en_route','in_progress','completed') AND professional_id IS NOT NULL)
    OR (status IN ('created','offered','expired') AND professional_id IS NULL)
    OR status = 'cancelled')
);
-- Backs the invariant checks: "active orders per professional".
CREATE INDEX orders_active_by_professional_idx ON orders (professional_id)
  WHERE status IN ('assigned','en_route','in_progress');

CREATE TABLE offers (
  id              bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  order_id        uuid    NOT NULL REFERENCES orders (id),
  professional_id bigint  NOT NULL REFERENCES professional_profiles (id),
  status          text    NOT NULL DEFAULT 'pending' CHECK (status IN
                    ('pending','accepted','declined','expired','invalidated','withdrawn')),
  wave            integer     NOT NULL,
  offered_at      timestamptz NOT NULL DEFAULT now(),
  responded_at    timestamptz,
  UNIQUE (order_id, professional_id)   -- each professional gets one offer per order, even across waves
);
-- Second line of defense for "one owner per order".
CREATE UNIQUE INDEX offers_one_accepted_per_order_idx ON offers (order_id) WHERE status = 'accepted';
CREATE INDEX offers_pending_by_professional_idx ON offers (professional_id) WHERE status = 'pending';

