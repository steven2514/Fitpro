#!/usr/bin/env bash
set -euo pipefail
project=${1:?Indica el proyecto Compose}
out=${2:?Indica el directorio de informes}
mkdir -p "$out"
temp=$(mktemp -d)
cache=$(mktemp -d)
trap 'rm -f "$temp/image.tar"; rmdir "$temp"; rm -rf "$cache"' EXIT

scan() {
  local service=$1 image=$2
  docker save "$image" -o "$temp/image.tar"
  docker run --rm --user "$(id -u):$(id -g)" -e HOME=/cache \
    -v "$temp:/input:ro" -v "$cache:/cache" -v "$out:/report" \
    aquasec/trivy:0.77.0@sha256:6c905f47039ccead7e05e9c452b9a880e02d5a410d7eb6b70fa71fd9f7f54a36 image \
    --input /input/image.tar --cache-dir /cache --scanners vuln --timeout 8m --format json \
    --output "/report/$service.json"
  python3 - "$service" "$out/$service.json" <<'PY'
import collections
import json
import sys
name, path = sys.argv[1:]
with open(path, encoding="utf-8") as source:
    report = json.load(source)
vulns = [item for result in report.get("Results") or [] for item in result.get("Vulnerabilities") or []]
counts = collections.Counter(v.get("Severity", "UNKNOWN") for v in vulns)
print(f"{name} ({report['Metadata']['ImageID']}): {len(vulns)} avisos ({dict(sorted(counts.items()))})")
for item in vulns:
    if item.get("Severity") in ("CRITICAL", "HIGH"):
        print(item["VulnerabilityID"], item["PkgName"], item["InstalledVersion"],
              item.get("FixedVersion") or "sin parche informado")
PY
}

for service in backend frontend db; do
  container=$(docker compose -p "$project" ps -q "$service")
  image=$(docker inspect --format '{{.Image}}' "$container")
  scan "$service" "$image"
done

if [[ ${RITUNEX_COMPARE_MYSQL:-false} == true ]]; then
  oracle='container-registry.oracle.com/mysql/community-server:8.4.13.1@sha256:c01dbe11c31f1a0c417eac202afbfba98b2a6fdbfd023eabe4f50c326f1ff55c'
  if docker pull "$oracle"; then
    scan mysql-oracle "$oracle"
  else
    echo 'Oracle Container Registry no permitió descargar la imagen alternativa.' >&2
  fi
fi
