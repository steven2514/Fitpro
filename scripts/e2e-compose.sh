#!/usr/bin/env bash
set -euo pipefail
project=ritunex-e2e-$$
root=$(pwd)
tls=$(mktemp -d)
cleanup() {
  docker compose -p "$project" down --volumes
  rm -f "$tls/key.pem" "$tls/cert.pem" "$tls/default.conf" "$tls/override.yml" "$tls/headers"
  rmdir "$tls"
}
trap cleanup EXIT
chmod 755 "$tls"
openssl req -x509 -newkey rsa:2048 -nodes -days 1 -subj '/CN=127.0.0.1' -addext 'subjectAltName=IP:127.0.0.1' \
  -keyout "$tls/key.pem" -out "$tls/cert.pem" 2>/dev/null
# The key is ephemeral and mounted read-only into the unprivileged test proxy.
chmod 644 "$tls/key.pem"
sed 's|listen 8080;|listen 8080 ssl; ssl_certificate /etc/nginx/e2e/cert.pem; ssl_certificate_key /etc/nginx/e2e/key.pem; ssl_protocols TLSv1.2 TLSv1.3;|' \
  frontend/nginx.conf > "$tls/default.conf"
cat > "$tls/override.yml" <<YAML
services:
  frontend:
    volumes:
      - "$tls:/etc/nginx/e2e:ro"
      - "$tls/default.conf:/etc/nginx/conf.d/default.conf:ro"
YAML
export COMPOSE_FILE="$root/compose.yml:$tls/override.yml"
export COOKIE_SEGURA=true
export RITUNEX_E2E_ORIGIN=https://127.0.0.1:5179
export RITUNEX_E2E_SELF_SIGNED=true
docker compose -p "$project" up -d --build
for attempt in $(seq 1 90); do
  if curl -fsS --cacert "$tls/cert.pem" "$RITUNEX_E2E_ORIGIN/api/v1/health/ready" >/dev/null; then break; fi
  if [ "$attempt" -eq 90 ]; then
    docker compose -p "$project" ps
    exit 1
  fi
  sleep 2
done
curl -fsS --cacert "$tls/cert.pem" -D "$tls/headers" "$RITUNEX_E2E_ORIGIN/api/v1/auth/csrf" >/dev/null
cookie=$(grep -i '^Set-Cookie:' "$tls/headers")
for attribute in Secure HttpOnly SameSite=Lax; do
  printf '%s\n' "$cookie" | grep -qi "$attribute"
done
echo 'HTTPS con certificado verificado y cookie Secure, HttpOnly y SameSite=Lax.'
docker compose -p "$project" exec -T db mysqlsh --no-defaults --pyc 'import os; session = mysql.get_session({"host":"127.0.0.1","user":os.environ["MYSQL_USER"],"password":os.environ["MYSQL_PASSWORD"],"schema":os.environ["MYSQL_DATABASE"]}); assert session.run_sql("SELECT COUNT(*) FROM flyway_schema_history WHERE success = TRUE").fetch_one()[0] == 14; session.close()'
hash=$(htpasswd -bnBC 10 '' "$RITUNEX_E2E_PASSWORD" | cut -c2-)
{
  for item in platform owner admin trainer member; do
    role=NULL
    if [ "$item" = platform ]; then role="'SUPER_ADMIN'"; fi
    printf "INSERT INTO global_identity(email,status,platform_role,password_hash,credential_version,created_at,updated_at) VALUES('%s.e2e@example.test','ACTIVE',%s,'%s',0,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6));\n" "$item" "$role" "$hash"
  done
} | docker compose -p "$project" exec -T db sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" exec mysql -u"$MYSQL_USER" "$MYSQL_DATABASE"'
(cd frontend && npm run test:e2e)
bash scripts/verify-mysql-restore.sh "$project"
bash scripts/audit-compose-images.sh "$project" "${RUNNER_TEMP:-/tmp}/ritunex-release-audit"
