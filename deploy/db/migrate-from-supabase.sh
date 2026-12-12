#!/usr/bin/env bash
# One-off copy of users + login rows from the old Supabase database into bank-postgres.
# UNTESTED: the Supabase project was unreachable on 2026-12-11 (tenant not found / NXDOMAIN).
# Only useful if the project is restored. Run from the dev machine; needs local Docker.
#
#   SUPABASE_URL='postgresql://postgres:<password>@db.<ref>.supabase.co:5432/postgres' \
#   ./deploy/db/migrate-from-supabase.sh
#
# Before running:
#  1. Start the app once against bank-postgres so Flyway has created the V1 schema.
#  2. bank-postgres must contain no rows in users/login (this script does not merge).
#  3. Check the Supabase data fits V1, or the load fails:
#       SELECT count(*) FROM users WHERE first_name IS NULL OR last_name IS NULL
#              OR email IS NULL OR phone IS NULL OR account_number IS NULL;
#       -- and duplicates in email / phone / account_number (V1 makes them UNIQUE)
set -euo pipefail

: "${SUPABASE_URL:?set SUPABASE_URL to the Supabase *direct* connection (port 5432, not the 6543 pooler)}"
cd "$(dirname "$0")/../.."
set -a; . ./.env; set +a     # DB_PASSWORD for bank-postgres
TARGET="postgresql://${DB_USER:-bank}:${DB_PASSWORD}@192.168.1.94:5433/bank"
PG="docker run --rm -i postgres:17"

echo "Dumping users + login from Supabase..."
$PG pg_dump "$SUPABASE_URL" --data-only --column-inserts --table=public.users --table=public.login > /tmp/supabase-data.sql

echo "Loading into bank-postgres..."
$PG psql "$TARGET" -v ON_ERROR_STOP=1 --single-transaction < /tmp/supabase-data.sql

echo "Resetting identity sequences..."
$PG psql "$TARGET" -v ON_ERROR_STOP=1 -c "
  SELECT setval(pg_get_serial_sequence('users','id'), COALESCE((SELECT max(id) FROM users), 1));
  SELECT setval(pg_get_serial_sequence('login','id'), COALESCE((SELECT max(id) FROM login), 1));"

echo "Row counts now:"
$PG psql "$TARGET" -tAc "SELECT 'users', count(*) FROM users UNION ALL SELECT 'login', count(*) FROM login"
rm -f /tmp/supabase-data.sql
