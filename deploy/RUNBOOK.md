# Awesome-Cars Deployment Runbook

This runbook matches [deployment-spec.yaml](deployment-spec.yaml): self-managed single Linux VM running Docker Compose (`frontend`, `backend`, `database`) deployed via GitHub Actions (push-based → GHCR → SSH, `recreate` strategy).

---

## Architecture Overview

| Service | Image | Container Port | Exposed on Host | Notes |
|---|---|---|---|---|
| `frontend` | `ghcr.io/<owner>/awesome-cars-frontend:<git-sha>` | `8080` | `80` (HTTP) | Non-root `nginx-unprivileged`, proxies `/api/` to `http://backend:8080` |
| `backend` | `ghcr.io/<owner>/awesome-cars-backend:<git-sha>` | `8080` | *(internal only)* | Non-root Java 21 JRE, Spring Boot 4.1.0 |
| `database` | `postgres:16` | `5432` | *(internal only)* | Named volume `postgres_data` |

> **Observability:** Disabled per deployment spec. Built-in `docker compose logs` remains available on the VM.

---

## One-Time Server Preparation

1. Ensure Docker Engine and Docker Compose v2 plugin are installed on the Linux VM, and port `80/tcp` is allowed by your firewall (keep `8080` and `5432` blocked externally).
2. Create the deployment directory (e.g., `/opt/awesome-cars`).
3. Copy `deploy/compose/compose.prod.yaml`, `deploy/compose/backup-db.sh`, and `deploy/compose/.env.example` into `/opt/awesome-cars/`.
4. Create `/opt/awesome-cars/.env` from `.env.example`, set strong values for `POSTGRES_PASSWORD` and `JWT_SECRET` (at least 32 random chars), and lock down permissions:
   ```bash
   chmod 600 /opt/awesome-cars/.env
   chmod +x /opt/awesome-cars/backup-db.sh
   ```
5. (Recommended) Schedule daily PostgreSQL backups via `crontab -e`:
   ```cron
   0 2 * * * /opt/awesome-cars/backup-db.sh /opt/awesome-cars/backups
   ```
   Copy backups off-host (e.g., `rclone`, `rsync`, or object storage) for disaster recovery.

---

## Required GitHub Repository Configuration

### Environment
Create a GitHub Environment named **`production`** with **Required reviewers** enabled so deploys pause for manual approval.

### Secrets (under `production` environment or repository secrets)
| Secret | Required | Description |
|---|---|---|
| `SSH_HOST` | Yes | Public IP or hostname of the VM |
| `SSH_USER` | Yes | Linux deploy user (in `docker` group) |
| `SSH_PRIVATE_KEY` | Yes | Dedicated Ed25519 private key matching `authorized_keys` on the VM |
| `SSH_KNOWN_HOSTS` | Yes | Output of `ssh-keyscan -t ed25519 -p <port> <host>` (verify fingerprint first) |
| `DEPLOY_PATH` | Yes | Absolute path on the VM (e.g., `/opt/awesome-cars`) |
| `SSH_PORT` | No | Defaults to `22` |
| `GHCR_USERNAME` | If private | GitHub username for pulling private GHCR images |
| `GHCR_TOKEN` | If private | Classic/fine-grained PAT with `read:packages` scope |

---

## Normal Deploy

### Local Development
```bash
docker compose -f deploy/compose/compose.yaml up --build
```
App is bound to loopback at `http://127.0.0.1:8080`.

### Production (automated via GitHub Actions)
1. Push or merge to `main`.
2. `test-frontend` and `test-backend` run automatically.
3. `build-and-push` builds both images tagged with the immutable `${{ github.sha }}`, scans them with Trivy (`CRITICAL,HIGH`), and pushes them to GHCR.
4. `deploy-prod` waits for manual approval on the `production` environment, copies `compose.prod.yaml` and `backup-db.sh`, records the previous `IMAGE_TAG` in `.previous_image_tag`, updates `.env`, and runs `docker compose pull` + `up -d --remove-orphans`.

### Production (manual on VM)
```bash
cd /opt/awesome-cars
# Set IMAGE_TAG=<git-sha> in .env first
docker compose -f compose.prod.yaml --env-file .env pull backend frontend
docker compose -f compose.prod.yaml --env-file .env up -d --remove-orphans
docker compose -f compose.prod.yaml --env-file .env ps
```

---

## Checking Status & Logs

```bash
cd /opt/awesome-cars
docker compose -f compose.prod.yaml --env-file .env ps
docker compose -f compose.prod.yaml --env-file .env logs --tail=100 backend frontend
```

---

## Rollback

### Option A — Roll back via GitHub Actions (recommended)
1. Open **Actions → CI/CD → Run workflow**.
2. Enter the previous working git SHA in `image_tag`.
3. Approve the `production` environment deployment.

### Option B — Roll back directly on the VM
```bash
cd /opt/awesome-cars
PREV_TAG="$(cat .previous_image_tag)"
echo "Rolling back to ${PREV_TAG}"
sed -i "s/^IMAGE_TAG=.*/IMAGE_TAG=${PREV_TAG}/" .env
docker compose -f compose.prod.yaml --env-file .env pull backend frontend
docker compose -f compose.prod.yaml --env-file .env up -d --remove-orphans
docker compose -f compose.prod.yaml --env-file .env ps
```

### Database Restore (only if a schema change broke compatibility)
> **Warning:** Restoring a backup overwrites current database contents. Take a safety backup first if possible.

```bash
cd /opt/awesome-cars
./backup-db.sh /opt/awesome-cars/backups
# Stop backend so no writes occur during restore
docker compose -f compose.prod.yaml --env-file .env stop backend

set -a && source .env && set +a
gunzip -c /opt/awesome-cars/backups/awesome-cars-<TIMESTAMP>.sql.gz \
  | docker compose -f compose.prod.yaml --env-file .env exec -T database \
    psql -U "${POSTGRES_USER}" -d "${POSTGRES_DB}"

docker compose -f compose.prod.yaml --env-file .env start backend
```

---

## Notes & Known Caveats

- **HTTP-only:** Traffic is unencrypted over port `80`. Add a TLS reverse proxy (e.g., Caddy or Nginx + Certbot) once a domain name is pointed at the VM.
- **Schema migrations:** Backend currently uses `spring.jpa.hibernate.ddl-auto=update`. Consider introducing Flyway or Liquibase for controlled, versioned migrations.
- **No app health endpoint:** `spring-boot-starter-actuator` is not installed. Container uptime only confirms the JVM/Nginx process is running.
- **Security:** `GHCR_TOKEN` (if needed) and `.env` must never be committed to Git. Keep `SSH_PRIVATE_KEY` dedicated to deployment.
