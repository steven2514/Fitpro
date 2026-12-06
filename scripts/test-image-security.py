import datetime
import importlib.util
import io
import json
from contextlib import redirect_stdout, redirect_stderr
from pathlib import Path
import tempfile
import unittest

spec = importlib.util.spec_from_file_location("gate", Path(__file__).with_name("check-image-security.py"))
gate = importlib.util.module_from_spec(spec)
spec.loader.exec_module(gate)


class ReleaseGateTest(unittest.TestCase):
    image_id = "sha256:" + "a" * 64

    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)
        self.exceptions = self.root / "exceptions.json"
        self.exceptions.write_text("[]", encoding="utf-8")
        for image in gate.REQUIRED_IMAGES:
            self.write_report(image, [])
        self.finding = {
            "Severity": "HIGH", "VulnerabilityID": "CVE-TEST", "PkgName": "module",
            "InstalledVersion": "1", "FixedVersion": "2",
        }

    def write_report(self, image, findings):
        (self.root / f"{image}.json").write_text(json.dumps({
            "SchemaVersion": 2, "Metadata": {"ImageID": self.image_id},
            "Results": [{"Target": "runtime", "Vulnerabilities": findings}],
        }), encoding="utf-8")

    def run_gate(self):
        with redirect_stdout(io.StringIO()), redirect_stderr(io.StringIO()):
            return gate.evaluate(self.root, self.exceptions, datetime.date(2026, 12, 6))

    def exception(self, **updates):
        entry = {
            "image": "db", "image_id": self.image_id, "target": "runtime",
            "id": "CVE-TEST", "package": "module", "installed": "1",
            "justification": "Ruta ausente", "mitigation": "Red privada", "approved_by": "maintainer",
            "approval_reference": "https://github.com/steven2514/Fitpro/pull/27#pullrequestreview-123",
            "expires_on": "2026-12-07",
        }
        self.exceptions.write_text(json.dumps([entry | updates]), encoding="utf-8")

    def test_non_blocking_severities_pass(self):
        self.write_report("db", [self.finding | {"Severity": "MEDIUM"}])
        self.assertEqual(self.run_gate(), 0)

    def test_high_and_critical_block(self):
        for severity in ("HIGH", "CRITICAL"):
            with self.subTest(severity=severity):
                self.write_report("db", [self.finding | {"Severity": severity}])
                self.assertEqual(self.run_gate(), 1)

    def test_exact_exception_is_required(self):
        self.write_report("db", [self.finding])
        self.exception()
        self.assertEqual(self.run_gate(), 0)
        self.exception(image_id="sha256:" + "b" * 64)
        self.assertEqual(self.run_gate(), 1)

    def test_expired_exception_blocks(self):
        self.write_report("db", [self.finding])
        self.exception(expires_on="2026-12-06")
        self.assertEqual(self.run_gate(), 1)

    def test_missing_report_fails_closed(self):
        (self.root / "db.json").unlink()
        with self.assertRaises(FileNotFoundError):
            self.run_gate()


if __name__ == "__main__":
    unittest.main()
