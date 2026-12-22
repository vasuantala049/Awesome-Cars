#!/usr/bin/env bash
set -euo pipefail

# Daily PostgreSQL backup script for Awesome-Cars (Docker Compose prod stack).
# Usage: ./backup-db.sh [backup_dir]
# Copy resulting backups off-host (e.g., rsync, rclone, S3) for disaster recovery.

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
COMPOSE_FILE="${SCRIPT_DIR}/compose.prod.yaml"
ENV_FILE="${SCRIPT_DIR}/.env"
BACKUP_DIR="${1:-${SCRIPT_DIR}/backups}"
RETENTION_DAYS="${RETENTION_DAYS:-14}"
TIMESTAMP="$(date -u +%Y%m%dT%H%M%SZ)"

if [[ ! -f "${ENV_FILE}" ]]; then
  echo "ERROR: ${ENV_FILE} not found." >&2
  exit 1
fi

set -a
# shellcheck source=/dev/null
source "${ENV_FILE}"
set +a

mkdir -p "${BACKUP_DIR}"
BACKUP_FILE="${BACKUP_DIR}/awesome-cars-${TIMESTAMP}.sql.gz"

docker compose -f "${COMPOSE_FILE}" --env-file "${ENV_FILE}" exec -T database \
  pg_dump -U "${POSTGRES_USER}" -d "${POSTGRES_DB}" | gzip > "${BACKUP_FILE}"

echo "Backup saved to ${BACKUP_FILE}"

find "${BACKUP_DIR}" -name 'awesome-cars-*.sql.gz' -type f -mtime "+${RETENTION_DAYS}" -delete
echo "Pruned backups older than ${RETENTION_DAYS} days from ${BACKUP_DIR}"
