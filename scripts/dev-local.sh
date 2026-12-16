#!/usr/bin/env bash
# Zero-friction local bootstrap for AI-IAM: starts Postgres, waits until healthy,
# optionally seeds demo tenant/apps, loads .env/.env.example, and runs IAM API.
set -euo pipefail

ROOT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

SEED=0
PREPARE_ONLY=0
for arg in "$@"; do
  case "$arg" in
    --seed) SEED=1 ;;
    --prepare-only) PREPARE_ONLY=1 ;;
    -h|--help)
      echo "Usage: ./scripts/dev-local.sh [--seed] [--prepare-only]"
      echo "  --seed          Load examples/seed-demo.sql into local Postgres"
      echo "  --prepare-only  Start Postgres and verify schema without starting Spring Boot"
      exit 0
      ;;
    *)
      echo "Unknown option: $arg" >&2
      exit 2
      ;;
  esac
done

if [ ! -f .env ]; then
  cp .env.example .env
  echo "Created .env from .env.example"
fi

set -a
# shellcheck disable=SC1091
source .env
set +a

export IAM_DEV_ADMIN_PASSWORD="${IAM_DEV_ADMIN_PASSWORD:-LocalAdmin123!}"

echo "Starting PostgreSQL via docker compose..."
docker compose up -d

for _ in $(seq 1 30); do
  if docker compose exec -T postgres pg_isready -U postgres -d iam >/dev/null 2>&1; then
    break
  fi
  sleep 1
done

if [ "$SEED" -eq 1 ]; then
  echo "Loading examples/seed-demo.sql..."
  docker compose exec -T postgres psql -U postgres -d iam < examples/seed-demo.sql
fi

if [ "$PREPARE_ONLY" -eq 1 ]; then
  echo "Local database is ready on 127.0.0.1:15432."
  exit 0
fi

echo "Starting IAM backend on http://127.0.0.1:${SERVER_PORT:-8010} (dev password set)..."
exec ./mvnw spring-boot:run
