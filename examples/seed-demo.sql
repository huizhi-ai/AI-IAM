-- Optional demo data. Flyway does not run this file.
-- psql "postgresql://postgres:change-me@127.0.0.1:15432/iam" -f examples/seed-demo.sql

INSERT INTO tenants (code, name, status)
VALUES ('demo', 'Demo', 'ACTIVE')
ON CONFLICT (code) DO NOTHING;

INSERT INTO apps (tenant_id, code, name, permission_prefix, description, sort_order, enabled)
SELECT t.id, 'desk', 'Desk', 'desk', 'Example app', 1, TRUE
FROM tenants t
WHERE t.code = 'demo'
  AND NOT EXISTS (
      SELECT 1 FROM apps a WHERE a.tenant_id = t.id AND a.code = 'desk'
  );

INSERT INTO apps (tenant_id, code, name, permission_prefix, description, sort_order, enabled)
SELECT t.id, 'notes', 'Notes', 'notes', 'Second example app', 2, TRUE
FROM tenants t
WHERE t.code = 'demo'
  AND NOT EXISTS (
      SELECT 1 FROM apps a WHERE a.tenant_id = t.id AND a.code = 'notes'
  );
