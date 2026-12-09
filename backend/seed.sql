INSERT INTO users (id, phone, name, role) VALUES
  ('11111111-1111-1111-1111-111111111111', '09170000001', 'Juan Dela Cruz', 'homeowner'),
  ('22222222-2222-2222-2222-222222222222', '09170000002', 'Mang Tony', 'technician'),
  ('33333333-3333-3333-3333-333333333333', '09170000003', 'Ate Maria', 'technician')
ON CONFLICT (phone) DO NOTHING;

INSERT INTO technicians (user_id, skills, bio, address, lat, lng, verification_status, is_available)
SELECT u.id, ARRAY['electrical','appliance'], 'Licensed electrician, 12 years experience.', 'Laguna', 14.17, 121.08, 'verified', true
FROM users u WHERE u.phone = '09170000002'
ON CONFLICT (user_id) DO NOTHING;

INSERT INTO technicians (user_id, skills, bio, address, lat, lng, verification_status, is_available)
SELECT u.id, ARRAY['plumbing'], 'Leak repair and pipe installation.', 'Laguna', 14.20, 121.10, 'pending', true
FROM users u WHERE u.phone = '09170000003'
ON CONFLICT (user_id) DO NOTHING;

INSERT INTO service_requests (homeowner_id, category, title, description, address, budget_min, budget_max, needs_inspection, status)
SELECT u.id, 'electrical', 'Breaker keeps tripping', 'Second floor outlet sparks when AC is on.', 'Block 5, Phase 2', 1500, 5000, true, 'open'
FROM users u WHERE u.phone = '09170000001'
ON CONFLICT DO NOTHING;

UPDATE technicians SET rating = 4.8, completed_jobs = 42
WHERE user_id = (SELECT id FROM users WHERE phone = '09170000002');
