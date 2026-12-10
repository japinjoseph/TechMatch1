CREATE EXTENSION IF NOT EXISTS "pgcrypto";
CREATE OR REPLACE FUNCTION set_updated_at() RETURNS trigger AS $$
BEGIN
  NEW.updated_at = now();
  RETURN NEW;
END;
$$ LANGUAGE plpgsql;


CREATE TABLE IF NOT EXISTS users (
  id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  phone       text NOT NULL UNIQUE,
  name        text NOT NULL,
  role        text NOT NULL CHECK (role IN ('homeowner','technician','admin')),
  bio         text NOT NULL DEFAULT '',
  address     text NOT NULL DEFAULT '',
  avatar_url  text NOT NULL DEFAULT '',
  sms_enabled boolean NOT NULL DEFAULT true,
  sms_number  text NOT NULL DEFAULT '',
  sms_gateway text NOT NULL DEFAULT '',
  password_hash text NOT NULL DEFAULT '',
  created_at  timestamptz NOT NULL DEFAULT now()
);

ALTER TABLE users ADD COLUMN IF NOT EXISTS password_hash text NOT NULL DEFAULT '';
ALTER TABLE users ADD COLUMN IF NOT EXISTS bio text NOT NULL DEFAULT '';
ALTER TABLE users ADD COLUMN IF NOT EXISTS address text NOT NULL DEFAULT '';
ALTER TABLE users ADD COLUMN IF NOT EXISTS avatar_url text NOT NULL DEFAULT '';
ALTER TABLE users ADD COLUMN IF NOT EXISTS sms_enabled boolean NOT NULL DEFAULT true;
ALTER TABLE users ADD COLUMN IF NOT EXISTS sms_number text NOT NULL DEFAULT '';
ALTER TABLE users ADD COLUMN IF NOT EXISTS sms_gateway text NOT NULL DEFAULT '';

CREATE TABLE IF NOT EXISTS otp_codes (
  phone       text PRIMARY KEY,
  code        text NOT NULL,
  expires_at  timestamptz NOT NULL,
  attempts    int NOT NULL DEFAULT 0
);
ALTER TABLE otp_codes ADD COLUMN IF NOT EXISTS name text NOT NULL DEFAULT '';
ALTER TABLE otp_codes ADD COLUMN IF NOT EXISTS address text NOT NULL DEFAULT '';
ALTER TABLE otp_codes ADD COLUMN IF NOT EXISTS role text NOT NULL DEFAULT 'homeowner';
ALTER TABLE otp_codes ADD COLUMN IF NOT EXISTS locked_until timestamptz;

CREATE TABLE IF NOT EXISTS password_reset_codes (
  phone       text PRIMARY KEY,
  code        text NOT NULL,
  expires_at  timestamptz NOT NULL,
  attempts    int NOT NULL DEFAULT 0,
  locked_until timestamptz
);

CREATE TABLE IF NOT EXISTS device_tokens (
  id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id      uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  token        text NOT NULL UNIQUE,
  last_seen_at timestamptz NOT NULL DEFAULT now(),
  updated_at   timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_devices_user ON device_tokens(user_id);


CREATE TABLE IF NOT EXISTS technicians (
  user_id            uuid PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
  skills             text[] NOT NULL DEFAULT '{}',
  bio                text NOT NULL DEFAULT '',
  address            text NOT NULL DEFAULT '',
  lat                double precision,
  lng                double precision,
  verification_status text NOT NULL DEFAULT 'unverified'
                       CHECK (verification_status IN ('unverified','pending','verified')),
  credentials        jsonb NOT NULL DEFAULT '[]'::jsonb,
  is_available       boolean NOT NULL DEFAULT true,
  rating             numeric(2,1) NOT NULL DEFAULT 0,
  completed_jobs     int NOT NULL DEFAULT 0,
  updated_at         timestamptz NOT NULL DEFAULT now()
);


CREATE TABLE IF NOT EXISTS service_requests (
  id              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  homeowner_id    uuid NOT NULL REFERENCES users(id),
  category        text NOT NULL CHECK (category IN ('electrical','plumbing','appliance','other')),
  title           text NOT NULL,
  description     text NOT NULL DEFAULT '',
  address         text NOT NULL DEFAULT '',
  lat             double precision,
  lng             double precision,
  budget_min      numeric(12,2),
  budget_max      numeric(12,2),
  needs_inspection boolean NOT NULL DEFAULT false,
  photo_url       text NOT NULL DEFAULT '',
  status          text NOT NULL DEFAULT 'open'
                  CHECK (status IN ('open','inspection','bidding','assigned','in_progress','completed','cancelled')),
  created_at      timestamptz NOT NULL DEFAULT now(),
  updated_at      timestamptz NOT NULL DEFAULT now()
);
ALTER TABLE service_requests ADD COLUMN IF NOT EXISTS photo_url text NOT NULL DEFAULT '';
ALTER TABLE service_requests ADD COLUMN IF NOT EXISTS video_url text NOT NULL DEFAULT '';
ALTER TABLE service_requests ADD COLUMN IF NOT EXISTS video_mime text NOT NULL DEFAULT '';
ALTER TABLE service_requests ADD COLUMN IF NOT EXISTS video_size_bytes int NOT NULL DEFAULT 0;
ALTER TABLE service_requests ADD COLUMN IF NOT EXISTS video_duration_sec int NOT NULL DEFAULT 0;

CREATE TABLE IF NOT EXISTS service_request_media (
  id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  request_id    uuid NOT NULL REFERENCES service_requests(id) ON DELETE CASCADE,
  kind          text NOT NULL CHECK (kind IN ('photo','video')),
  url           text NOT NULL,
  mime          text NOT NULL DEFAULT '',
  size_bytes    int NOT NULL DEFAULT 0,
  duration_sec  int NOT NULL DEFAULT 0,
  sort_order    int NOT NULL DEFAULT 0,
  created_at    timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_request_media ON service_request_media(request_id, sort_order);

CREATE TABLE IF NOT EXISTS request_comments (
  id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  request_id    uuid NOT NULL REFERENCES service_requests(id) ON DELETE CASCADE,
  technician_id uuid NOT NULL REFERENCES technicians(user_id),
  body          text NOT NULL,
  created_at    timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_request_comments ON request_comments(request_id, created_at);
CREATE INDEX IF NOT EXISTS idx_requests_status ON service_requests(status, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_requests_homeowner ON service_requests(homeowner_id);


CREATE TABLE IF NOT EXISTS bids (
  id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  request_id    uuid NOT NULL REFERENCES service_requests(id) ON DELETE CASCADE,
  technician_id uuid NOT NULL REFERENCES technicians(user_id),
  amount        numeric(12,2) NOT NULL CHECK (amount > 0),
  note          text NOT NULL DEFAULT '',
  kind          text NOT NULL DEFAULT 'quote' CHECK (kind IN ('quote','inspection')),
  status        text NOT NULL DEFAULT 'pending'
                CHECK (status IN ('pending','accepted','rejected','withdrawn','expired')),
  valid_until   timestamptz,
  created_at    timestamptz NOT NULL DEFAULT now(),
  updated_at    timestamptz NOT NULL DEFAULT now(),
  UNIQUE (request_id, technician_id, kind)
);
CREATE INDEX IF NOT EXISTS idx_bids_request ON bids(request_id, status);


CREATE TABLE IF NOT EXISTS inspections (
  id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  request_id    uuid NOT NULL REFERENCES service_requests(id) ON DELETE CASCADE,
  bid_id        uuid REFERENCES bids(id),
  technician_id uuid NOT NULL REFERENCES technicians(user_id),
  scheduled_at  timestamptz,
  notes         text NOT NULL DEFAULT '',
  final_amount  numeric(12,2),
  status        text NOT NULL DEFAULT 'scheduled'
                CHECK (status IN ('scheduled','done','cancelled')),
  created_at    timestamptz NOT NULL DEFAULT now(),
  updated_at    timestamptz NOT NULL DEFAULT now()
);


CREATE TABLE IF NOT EXISTS jobs (
  id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  request_id    uuid NOT NULL REFERENCES service_requests(id),
  bid_id        uuid NOT NULL REFERENCES bids(id),
  homeowner_id  uuid NOT NULL REFERENCES users(id),
  technician_id uuid NOT NULL REFERENCES technicians(user_id),
  amount        numeric(12,2) NOT NULL,
  status        text NOT NULL DEFAULT 'assigned'
                CHECK (status IN ('assigned','in_progress','completed','cancelled')),
  started_at    timestamptz,
  completed_at  timestamptz,
  created_at    timestamptz NOT NULL DEFAULT now(),
  updated_at    timestamptz NOT NULL DEFAULT now(),
  UNIQUE (request_id)
);
CREATE INDEX IF NOT EXISTS idx_jobs_technician ON jobs(technician_id);
CREATE INDEX IF NOT EXISTS idx_jobs_homeowner ON jobs(homeowner_id);


CREATE TABLE IF NOT EXISTS reviews (
  id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  job_id        uuid NOT NULL UNIQUE REFERENCES jobs(id) ON DELETE CASCADE,
  reviewer_id   uuid NOT NULL REFERENCES users(id),
  technician_id uuid NOT NULL REFERENCES technicians(user_id),
  rating        int NOT NULL CHECK (rating BETWEEN 1 AND 5),
  sentiment     text CHECK (sentiment IN ('good','poor')),
  comment       text NOT NULL DEFAULT '',
  created_at    timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_reviews_tech ON reviews(technician_id);


CREATE TABLE IF NOT EXISTS notifications (
  id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id    uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  request_id uuid REFERENCES service_requests(id) ON DELETE SET NULL,
  title      text NOT NULL,
  body       text NOT NULL,
  type       text NOT NULL DEFAULT 'info',
  delivered_via text NOT NULL DEFAULT 'push' CHECK (delivered_via IN ('push','sms','both','none')),
  is_read    boolean NOT NULL DEFAULT false,
  created_at timestamptz NOT NULL DEFAULT now()
);
ALTER TABLE notifications ADD COLUMN IF NOT EXISTS request_id uuid;
CREATE INDEX IF NOT EXISTS idx_notifications_user ON notifications(user_id, created_at DESC);

CREATE TABLE IF NOT EXISTS messages (
  id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  request_id  uuid NOT NULL REFERENCES service_requests(id) ON DELETE CASCADE,
  sender_id   uuid NOT NULL REFERENCES users(id),
  receiver_id uuid NOT NULL REFERENCES users(id),
  body        text NOT NULL,
  is_read     boolean NOT NULL DEFAULT false,
  created_at  timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_messages_request ON messages(request_id, created_at);
CREATE INDEX IF NOT EXISTS idx_messages_receiver ON messages(receiver_id, is_read);

CREATE TABLE IF NOT EXISTS sms_logs (
  id        bigserial PRIMARY KEY,
  phone     text NOT NULL,
  direction text NOT NULL CHECK (direction IN ('in','out')),
  message   text NOT NULL,
  status    text NOT NULL DEFAULT 'sent',
  provider  text NOT NULL DEFAULT 'log',
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS webhook_events (
  key         text PRIMARY KEY,
  owner_nonce text NOT NULL,
  created_at  timestamptz NOT NULL DEFAULT now(),
  expires_at  timestamptz NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_webhook_events_expiry ON webhook_events(expires_at);

CREATE TABLE IF NOT EXISTS rate_limits (
  key          text PRIMARY KEY,
  count        int NOT NULL DEFAULT 0,
  window_start timestamptz NOT NULL DEFAULT now(),
  reset_at     timestamptz NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_rate_limits_reset ON rate_limits(reset_at);


DROP TRIGGER IF EXISTS trg_technicians_updated ON technicians;
CREATE TRIGGER trg_technicians_updated BEFORE UPDATE ON technicians
  FOR EACH ROW EXECUTE FUNCTION set_updated_at();

DROP TRIGGER IF EXISTS trg_requests_updated ON service_requests;
CREATE TRIGGER trg_requests_updated BEFORE UPDATE ON service_requests
  FOR EACH ROW EXECUTE FUNCTION set_updated_at();

DROP TRIGGER IF EXISTS trg_bids_updated ON bids;
CREATE TRIGGER trg_bids_updated BEFORE UPDATE ON bids
  FOR EACH ROW EXECUTE FUNCTION set_updated_at();

DROP TRIGGER IF EXISTS trg_inspections_updated ON inspections;
CREATE TRIGGER trg_inspections_updated BEFORE UPDATE ON inspections
  FOR EACH ROW EXECUTE FUNCTION set_updated_at();

DROP TRIGGER IF EXISTS trg_jobs_updated ON jobs;
CREATE TRIGGER trg_jobs_updated BEFORE UPDATE ON jobs
  FOR EACH ROW EXECUTE FUNCTION set_updated_at();

DROP TRIGGER IF EXISTS trg_devices_updated ON device_tokens;
CREATE TRIGGER trg_devices_updated BEFORE UPDATE ON device_tokens
  FOR EACH ROW EXECUTE FUNCTION set_updated_at();
