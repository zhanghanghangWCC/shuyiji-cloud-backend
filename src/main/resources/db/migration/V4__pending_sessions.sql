CREATE TABLE IF NOT EXISTS pending_sessions (
  token_hash VARCHAR(64) PRIMARY KEY,
  openid VARCHAR(128) NOT NULL,
  name VARCHAR(40) NOT NULL DEFAULT '',
  role VARCHAR(10) NOT NULL DEFAULT 'student',
  expires_at VARCHAR(30) NOT NULL
);
