CREATE TABLE IF NOT EXISTS releases (
  service_name VARCHAR(64) NOT NULL,
  version      VARCHAR(32) NOT NULL,
  healthy      BOOLEAN NOT NULL,
  changelog    TEXT NOT NULL,
  PRIMARY KEY (service_name, version)
);

CREATE TABLE IF NOT EXISTS service_state (
  session_id      VARCHAR(64) NOT NULL,
  service_name    VARCHAR(64) NOT NULL,
  env             VARCHAR(16) NOT NULL,
  current_version VARCHAR(32) NOT NULL,
  replicas        INT NOT NULL CHECK (replicas BETWEEN 1 AND 20),
  deploy_frozen   BOOLEAN NOT NULL DEFAULT FALSE,
  error_rate      NUMERIC(6,4) NOT NULL,
  updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  PRIMARY KEY (session_id, service_name, env)
);

CREATE TABLE IF NOT EXISTS deploys (
  id           BIGSERIAL PRIMARY KEY,
  session_id   VARCHAR(64) NOT NULL,
  service_name VARCHAR(64) NOT NULL,
  env          VARCHAR(16) NOT NULL,
  version      VARCHAR(32) NOT NULL,
  kind         VARCHAR(16) NOT NULL DEFAULT 'DEPLOY' CHECK (kind IN ('DEPLOY','ROLLBACK')),
  healthy      BOOLEAN NOT NULL,
  changelog    TEXT,
  deployed_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
  step_key     VARCHAR(128),
  UNIQUE (session_id, step_key)
);
CREATE INDEX IF NOT EXISTS idx_deploys_lookup ON deploys (session_id, service_name, env, deployed_at DESC);

CREATE TABLE IF NOT EXISTS app_logs (
  id           BIGSERIAL PRIMARY KEY,
  session_id   VARCHAR(64) NOT NULL,
  service_name VARCHAR(64) NOT NULL,
  level        VARCHAR(8) NOT NULL,
  message      TEXT NOT NULL,
  logged_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_logs_lookup ON app_logs (session_id, service_name, logged_at DESC);

CREATE TABLE IF NOT EXISTS incident_events (
  id           BIGSERIAL PRIMARY KEY,
  session_id   VARCHAR(64) NOT NULL,
  kind         VARCHAR(16) NOT NULL CHECK (kind IN ('STATUS_UPDATE','PAGE','RETRACTION')),
  service_name VARCHAR(64),
  severity     VARCHAR(8),
  message      TEXT NOT NULL,
  step_key     VARCHAR(128),
  created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (session_id, step_key)
);

CREATE TABLE IF NOT EXISTS runs (
  id            VARCHAR(64) PRIMARY KEY,
  session_id    VARCHAR(64) NOT NULL,
  goal          TEXT NOT NULL,
  actor         VARCHAR(64) NOT NULL,
  role          VARCHAR(32) NOT NULL,
  via           VARCHAR(16) NOT NULL CHECK (via IN ('INTENT','MANUAL')),
  source        VARCHAR(16) NOT NULL CHECK (source IN ('GEMINI','FALLBACK','MANUAL')),
  status        VARCHAR(24) NOT NULL CHECK (status IN ('DENIED','PLANNED','AWAITING_APPROVAL','APPROVED','CANCELLED','RUNNING','SUCCEEDED','COMPENSATING','ROLLED_BACK','COMPENSATION_FAILED','ABORTED')),
  outcome       TEXT,
  approved_by   VARCHAR(64),
  approver_role VARCHAR(32),
  plan_json     JSONB NOT NULL,
  verdicts_json JSONB NOT NULL,
  created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_runs_session ON runs (session_id, created_at DESC);

CREATE TABLE IF NOT EXISTS run_steps (
  id               VARCHAR(64) PRIMARY KEY,
  session_id       VARCHAR(64) NOT NULL,
  run_id           VARCHAR(64) NOT NULL REFERENCES runs(id) ON DELETE CASCADE,
  step_index       INT NOT NULL,
  action           VARCHAR(64) NOT NULL,
  params_json      JSONB NOT NULL,
  guard_json       JSONB,
  verdict          VARCHAR(48) NOT NULL,
  status           VARCHAR(24) NOT NULL CHECK (status IN ('PENDING','RUNNING','VERIFYING','SUCCEEDED','SKIPPED','FAILED','COMPENSATED','NOT_COMPENSABLE')),
  idempotency_key  VARCHAR(128) NOT NULL,
  before_json      JSONB,
  after_json       JSONB,
  result_json      JSONB,
  error_message    TEXT,
  attempts         INT NOT NULL DEFAULT 0,
  UNIQUE (session_id, idempotency_key)
);

CREATE TABLE IF NOT EXISTS audit_log (
  seq          BIGSERIAL PRIMARY KEY,
  session_id   VARCHAR(64) NOT NULL,
  session_seq  INT NOT NULL,
  run_id       VARCHAR(64),
  step_id      VARCHAR(64),
  actor        VARCHAR(64) NOT NULL,
  role         VARCHAR(32) NOT NULL,
  via          VARCHAR(16) NOT NULL,
  event_type   VARCHAR(32) NOT NULL,
  payload_text TEXT NOT NULL,
  prev_hash    CHAR(64) NOT NULL,
  entry_hash   CHAR(64) NOT NULL,
  created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (session_id, session_seq)
);

CREATE TABLE IF NOT EXISTS chaos_config (
  session_id         VARCHAR(64) NOT NULL,
  action_name        VARCHAR(64) NOT NULL,
  fault_mode         VARCHAR(24) NOT NULL CHECK (fault_mode IN ('NONE','FAIL_BEFORE_APPLY','TIMEOUT_AFTER_APPLY','PARTIAL_APPLY','LATENCY_SPIKE')),
  remaining_failures INT NOT NULL DEFAULT 0,
  delay_ms           INT NOT NULL DEFAULT 0,
  PRIMARY KEY (session_id, action_name)
);

CREATE TABLE IF NOT EXISTS shop_request_events (
  id              BIGSERIAL PRIMARY KEY,
  session_id      VARCHAR(64) NOT NULL,
  environment     VARCHAR(16) NOT NULL CHECK (environment IN ('prod','staging')),
  sample_id       VARCHAR(64),
  source          VARCHAR(16) NOT NULL CHECK (source IN ('shopper','probe','verification')),
  module          VARCHAR(16) NOT NULL CHECK (module IN ('auth','order','payment','shop')),
  method          VARCHAR(8) NOT NULL,
  path            VARCHAR(128) NOT NULL,
  status          INT NOT NULL CHECK (status BETWEEN 100 AND 599),
  latency_ms      BIGINT NOT NULL CHECK (latency_ms >= 0),
  release_sha     CHAR(40) NOT NULL,
  occurred_at     TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_shop_events_session
  ON shop_request_events (session_id, environment, occurred_at DESC);
CREATE INDEX IF NOT EXISTS idx_shop_events_sample
  ON shop_request_events (session_id, source, sample_id, path);

CREATE TABLE IF NOT EXISTS shop_releases (
  release_sha     CHAR(40) PRIMARY KEY,
  healthy         BOOLEAN NOT NULL DEFAULT FALSE,
  source          VARCHAR(32) NOT NULL,
  verified_at     TIMESTAMPTZ,
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_shop_releases_healthy
  ON shop_releases (healthy, created_at DESC);
