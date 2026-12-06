"""Block release preparation when the scanned runtime images have open severe findings."""
import datetime
import json
from pathlib import Path
import re
import sys

REQUIRED_IMAGES = ("backend", "frontend", "db")
BLOCKING_SEVERITIES = {"CRITICAL", "HIGH"}
DIGEST = re.compile(r"sha256:[0-9a-f]{64}")


def load(path):
    with path.open(encoding="utf-8") as source:
        return json.load(source)


def exception_key(entry):
    return tuple(entry[key] for key in ("image", "image_id", "target", "id", "package", "installed"))


def read_exceptions(path, today):
    active = {}
    entries = load(path)
    if not isinstance(entries, list):
        raise ValueError("Las excepciones deben ser una lista.")
    for entry in entries:
        key = exception_key(entry)
        if not all(isinstance(field, str) and field.strip() for field in key):
            raise ValueError("Una excepción carece de alcance exacto.")
        if entry["image"] not in REQUIRED_IMAGES or not DIGEST.fullmatch(entry["image_id"]):
            raise ValueError("La excepción debe identificar una imagen escaneada por su ID inmutable.")
        for field in ("justification", "mitigation", "approved_by", "approval_reference"):
            if not isinstance(entry[field], str) or not entry[field].strip():
                raise ValueError(f"La excepción {key} carece de {field}.")
        if not re.fullmatch(r"https://github\.com/steven2514/Fitpro/pull/[1-9][0-9]*#pullrequestreview-[1-9][0-9]*",
                            entry["approval_reference"]):
            raise ValueError(f"La excepción {key} requiere el enlace a la aprobación de GitHub.")
        expiration = datetime.date.fromisoformat(entry["expires_on"])
        if expiration <= today:
            print(f"Excepción vencida para {key} ({expiration})", file=sys.stderr)
            continue
        if key in active:
            raise ValueError(f"Excepción duplicada para {key}.")
        active[key] = entry
    return active


def evaluate(report_dir, exceptions, today):
    active = read_exceptions(exceptions, today)
    blocked = 0
    for image in REQUIRED_IMAGES:
        report = load(report_dir / f"{image}.json")
        image_id = report["Metadata"]["ImageID"]
        if report["SchemaVersion"] != 2 or not DIGEST.fullmatch(image_id) or not report["Results"]:
            raise ValueError(f"El informe de {image} no acredita un escaneo de imagen completo.")
        for target in report["Results"]:
            for finding in target.get("Vulnerabilities") or []:
                if finding["Severity"] not in BLOCKING_SEVERITIES:
                    continue
                key = (image, image_id, target["Target"], finding["VulnerabilityID"],
                       finding["PkgName"], finding["InstalledVersion"])
                approval = active.get(key)
                fix = finding.get("FixedVersion") or "sin parche informado"
                detail = f"{finding['Severity']} {' | '.join(key)} | parche: {fix}"
                if approval:
                    print(f"EXCEPCIÓN {detail} | vence {approval['expires_on']} | {approval['approval_reference']}")
                else:
                    print(f"BLOQUEO {detail}", file=sys.stderr)
                    blocked += 1
    print(f"Hallazgos críticos o altos sin excepción vigente: {blocked}")
    return 1 if blocked else 0


if __name__ == "__main__":
    try:
        sys.exit(evaluate(Path(sys.argv[1]), Path(sys.argv[2]), datetime.datetime.now(datetime.UTC).date()))
    except (OSError, ValueError, TypeError, KeyError, IndexError) as error:
        print(f"No se pudo verificar la seguridad de las imágenes: {error}", file=sys.stderr)
        sys.exit(2)
