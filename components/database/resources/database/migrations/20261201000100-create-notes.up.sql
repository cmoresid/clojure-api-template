-- The example domain: notes owned by a user.
CREATE TABLE notes (
  id         uuid PRIMARY KEY DEFAULT uuidv7(),
  user_id    uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
  title      text NOT NULL,
  body       text NOT NULL DEFAULT '',
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);
--;;
-- Keyset pagination: newest first by id (UUIDv7 ids sort by creation time).
CREATE INDEX notes_user_id_id_idx ON notes (user_id, id DESC);
