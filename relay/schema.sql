-- Pakka relay. Tokens are stored only as SHA-256 hashes. Alerts hold enums only and are deleted on resolve.
CREATE TABLE IF NOT EXISTS homes (
  id TEXT PRIMARY KEY,
  label TEXT NOT NULL,
  device_hash TEXT UNIQUE NOT NULL,
  child_hash TEXT UNIQUE NOT NULL,
  link_code TEXT UNIQUE,
  link_expires INTEGER,
  tg_chat INTEGER,
  ntfy_topic TEXT NOT NULL,
  allowed TEXT NOT NULL DEFAULT '[]',
  created INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS alerts (
  id TEXT PRIMARY KEY,
  home_id TEXT NOT NULL,
  type TEXT NOT NULL,
  key TEXT NOT NULL,
  night INTEGER NOT NULL,
  created INTEGER NOT NULL,
  msg_ref TEXT,
  UNIQUE (home_id, key)
);
