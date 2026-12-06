#!/usr/bin/env python3
"""Report public advisory IDs for Maven runtime dependencies resolved by dependency:list."""

import json
import re
import sys
from pathlib import Path
from urllib.request import Request, urlopen

source = Path(sys.argv[1]).read_text(encoding="utf-8")
entries = sorted(set(re.findall(r"^\s+([^:\s]+):([^:\s]+):[^:\s]+:([^:\s]+):(?:compile|runtime)\b",
                                source, re.MULTILINE)))
if not entries:
    raise SystemExit("El inventario Maven está vacío o utiliza un formato diferente.")

queries = [{"package": {"ecosystem": "Maven", "name": f"{group}:{name}"}, "version": version}
           for group, name, version in entries]
request = Request("https://api.osv.dev/v1/querybatch", data=json.dumps({"queries": queries}).encode(),
                  headers={"Content-Type": "application/json"})
with urlopen(request, timeout=30) as response:
    results = json.load(response)["results"]
if len(results) != len(entries):
    raise SystemExit("OSV devolvió un inventario incompleto.")

print(f"Dependencias Maven verificadas: {len(entries)}")
for (group, name, version), result in zip(entries, results):
    for advisory in result.get("vulns", []):
        print(f"{group}:{name} {version} {advisory['id']}")
