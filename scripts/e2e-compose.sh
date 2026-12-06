#!/usr/bin/env bash
set -euo pipefail
project=ritunex-e2e-$$
trap 'docker compose -p "$project" down --volumes' EXIT
docker compose -p "$project" up -d --build
for attempt in $(seq 1 90); do
  if curl -fsS http://127.0.0.1:5179/api/v1/health/ready >/dev/null; then break; fi
  if [ "$attempt" -eq 90 ]; then
    docker compose -p "$project" ps
    exit 1
  fi
  sleep 2
done
hash=$(htpasswd -bnBC 10 '' "$RITUNEX_E2E_PASSWORD" | cut -c2-)
{
  for item in platform owner admin trainer member; do
    role=NULL
    if [ "$item" = platform ]; then role="'SUPER_ADMIN'"; fi
    printf "INSERT INTO global_identity(email,status,platform_role,password_hash,credential_version,created_at,updated_at) VALUES('%s.e2e@example.test','ACTIVE',%s,'%s',0,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6));\n" "$item" "$role" "$hash"
  done
} | docker compose -p "$project" exec -T db sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" exec mysql -u"$MYSQL_USER" "$MYSQL_DATABASE"'
cd frontend
npm run test:e2e
