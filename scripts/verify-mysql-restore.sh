#!/usr/bin/env bash
set -euo pipefail

project=${1:?Indica el proyecto Compose ficticio}
case "$project" in ritunex-e2e-*) ;; *) echo 'El ensayo solo admite un proyecto E2E desechable.' >&2; exit 2;; esac
instance="$project-restore"
temp=$(mktemp -d)
cleanup() {
  docker rm -f "$instance" >/dev/null 2>&1 || true
  rm -f "$temp/backup.sql" "$temp/source.tsv" "$temp/restored.tsv" "$temp/mysql.env"
  rmdir "$temp"
}
trap cleanup EXIT
chmod 700 "$temp"

docker compose -p "$project" exec -T db sh -ec '
  export MYSQL_PWD="$MYSQL_ROOT_PASSWORD"
  exec mysqldump -uroot --single-transaction --set-gtid-purged=OFF --no-tablespaces --databases "$MYSQL_DATABASE"
' > "$temp/backup.sql"
test -s "$temp/backup.sql"
printf 'MYSQL_ROOT_PASSWORD=%s\n' "$(openssl rand -hex 24)" > "$temp/mysql.env"
source_container=$(docker compose -p "$project" ps -q db)
source_image=$(docker inspect --format '{{.Image}}' "$source_container")
docker run -d --name "$instance" --network none --tmpfs /var/lib/mysql --env-file "$temp/mysql.env" "$source_image" >/dev/null
for attempt in $(seq 1 60); do
  if docker exec "$instance" sh -ec 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot -N -e "SELECT 1"' >/dev/null 2>&1; then
    if docker exec "$instance" sh -ec 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot -N -e "SELECT @@skip_networking"' | grep -qx 0; then break; fi
  fi
  if [ "$attempt" -eq 60 ]; then
    echo 'La instancia de restauración no inició.' >&2
    exit 1
  fi
  sleep 2
done

docker exec -i "$instance" sh -ec 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot' < "$temp/backup.sql"

validation=$(cat <<'SQL'
SELECT COUNT(*) FROM flyway_schema_history WHERE success=TRUE;
SELECT COUNT(*) FROM tenant;
SELECT COUNT(*) FROM global_identity;
SELECT COUNT(*) FROM tenant_membership;
SELECT COUNT(*) FROM cliente;
SELECT COUNT(*) FROM suscripcion;
SELECT COUNT(*) FROM gym_payment;
SELECT COUNT(*) FROM gym_attendance;
SELECT COUNT(*) FROM rutina;
SELECT COUNT(*) FROM alimentacion;
SELECT COUNT(*) FROM platform_audit;
SELECT COUNT(*) FROM personal_workout;
SELECT COUNT(*) FROM workout_session;
SELECT COUNT(*) FROM workout_session_command;
SELECT COUNT(*) FROM workout_exercise_history;
CHECKSUM TABLE tenant,global_identity,tenant_membership,cliente,suscripcion,gym_payment,gym_attendance,rutina,alimentacion,platform_audit,personal_workout,workout_session,workout_session_command,workout_exercise_history,flyway_schema_history EXTENDED;
SELECT COUNT(*) FROM gym_payment p LEFT JOIN suscripcion s
  ON p.tenant_id=s.tenant_id AND p.subscription_id=s.idSuscripcion AND p.client_id=s.idCliente
  WHERE s.idSuscripcion IS NULL;
SELECT COUNT(*) FROM gym_attendance a LEFT JOIN cliente c
  ON a.client_id=c.idCliente AND a.tenant_id=c.tenant_id WHERE c.idCliente IS NULL;
SQL
)
printf '%s\n' "$validation" | docker compose -p "$project" exec -T db sh -ec '
  MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot --batch --skip-column-names ritunex
' > "$temp/source.tsv"
printf '%s\n' "$validation" | docker exec -i "$instance" sh -ec '
  MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot --batch --skip-column-names ritunex
' > "$temp/restored.tsv"
diff -u "$temp/source.tsv" "$temp/restored.tsv"
test "$(head -n 1 "$temp/restored.tsv")" = "16"
test "$(tail -n 2 "$temp/restored.tsv" | sort -u)" = "0"
echo 'Respaldo restaurado en una segunda instancia MySQL 8.4 sin red. Coinciden 15 conteos y 15 checksums, sin relaciones huérfanas.'
