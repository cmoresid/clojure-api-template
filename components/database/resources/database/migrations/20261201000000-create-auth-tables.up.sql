-- Users, sessions, one-time tokens (password reset, email verification) and
-- login/registration attempts used for throttling. Ids are UUIDv7 (time-ordered).

CREATE TABLE users (
  id                uuid PRIMARY KEY DEFAULT uuidv7(),
  email             text NOT NULL UNIQUE CHECK (email = lower(email)),
  password_hash     text NOT NULL,
  role              text NOT NULL DEFAULT 'user' CHECK (role IN ('user', 'admin')),
  email_verified_at timestamptz,
  created_at        timestamptz NOT NULL DEFAULT now(),
  updated_at        timestamptz NOT NULL DEFAULT now()
);
--;;
-- Only the SHA-256 hash of a session token is stored.
CREATE TABLE sessions (
  id                  uuid PRIMARY KEY DEFAULT uuidv7(),
  user_id             uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
  token_hash          bytea NOT NULL UNIQUE,
  created_at          timestamptz NOT NULL,
  last_seen_at        timestamptz NOT NULL,
  expires_at          timestamptz NOT NULL,
  absolute_expires_at timestamptz NOT NULL,
  revoked_at          timestamptz,
  user_agent          text,
  ip                  text
);
--;;
CREATE INDEX sessions_user_id_idx ON sessions (user_id);
--;;
CREATE TABLE one_time_tokens (
  id         uuid PRIMARY KEY DEFAULT uuidv7(),
  user_id    uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
  purpose    text NOT NULL CHECK (purpose IN ('password-reset', 'email-verification')),
  token_hash bytea NOT NULL UNIQUE,
  expires_at timestamptz NOT NULL,
  used_at    timestamptz,
  created_at timestamptz NOT NULL
);
--;;
CREATE INDEX one_time_tokens_user_id_idx ON one_time_tokens (user_id, purpose);
--;;
CREATE TABLE auth_attempts (
  id           bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  key          text NOT NULL,
  attempted_at timestamptz NOT NULL
);
--;;
CREATE INDEX auth_attempts_key_idx ON auth_attempts (key, attempted_at);
