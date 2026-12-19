CREATE TABLE users (
  id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  email         text        NOT NULL,
  password_hash text        NOT NULL,
  created_at    timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX users_email_lower_idx ON users (lower(email));

-- Roles are explicit grants, the only source for the JWT roles claim. Profiles hold
-- role-specific data but do not grant anything by existing.
CREATE TABLE user_roles (
  user_id uuid NOT NULL REFERENCES users (id),
  role    text NOT NULL CHECK (role IN ('client', 'professional', 'admin')),
  PRIMARY KEY (user_id, role)
);

CREATE TABLE client_profiles (
  id           bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  user_id      uuid   NOT NULL UNIQUE REFERENCES users (id),
  display_name text   NOT NULL,
  default_lat  double precision CHECK (default_lat BETWEEN -90 AND 90),
  default_lon  double precision CHECK (default_lon BETWEEN -180 AND 180),
  CHECK ((default_lat IS NULL) = (default_lon IS NULL))
);

CREATE TABLE professional_profiles (
  id           bigint  GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  user_id      uuid    NOT NULL UNIQUE REFERENCES users (id),
  display_name text    NOT NULL,
  online       boolean NOT NULL DEFAULT false,
  capacity     integer NOT NULL DEFAULT 1 CHECK (capacity >= 1),
  active_count integer NOT NULL DEFAULT 0 CHECK (active_count >= 0),
  CONSTRAINT active_within_capacity CHECK (active_count <= capacity)
);

-- Separate from professional_profiles on purpose: position updates are frequent
-- and must not contend for the row lock that accept takes on the profile.
CREATE TABLE professional_locations (
  professional_id bigint PRIMARY KEY REFERENCES professional_profiles (id),
  lat             double precision NOT NULL CHECK (lat BETWEEN -90 AND 90),
  lon             double precision NOT NULL CHECK (lon BETWEEN -180 AND 180),
  updated_at      timestamptz      NOT NULL DEFAULT now()
);
