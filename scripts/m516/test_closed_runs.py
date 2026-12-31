import json
import shutil
import tempfile
import unittest
from decimal import Decimal
from pathlib import Path

import closed_runs as closed


class ClosedRunsTest(unittest.TestCase):
    def test_both_holds_retained(self):
        audit = closed.verify()
        self.assertEqual(audit["attempts"], 90)
        self.assertEqual(audit["reservations"], {
            "M022": Decimal("0.011605440"), "M514-038": Decimal("0.014868480")})
        self.assertEqual(audit["exposure"], Decimal("0.049762592"))
        self.assertEqual(audit["headroom"], Decimal("0.450237408"))
        self.assertEqual(audit["admission"], "BLOCKED")

    def test_changed_evidence_blocks_reporting(self):
        for name in closed.ARCHIVES:
            with self.subTest(name=name), tempfile.TemporaryDirectory() as tmp:
                root = Path(tmp)
                for directory in closed.ARCHIVES:
                    shutil.copytree(closed.ROOT / directory, root / directory)
                turn = root / name / "turns" / (closed.POSITIONS[name][-1] + ".json")
                record = json.loads(turn.read_bytes())
                record["ledger"]["reserved_usd"] = 0
                turn.write_text(json.dumps(record))
                with self.assertRaisesRegex(ValueError, "archive changed"):
                    closed.verify(root)

    def test_missing_archive_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            with self.assertRaisesRegex(ValueError, "missing"):
                closed.verify(Path(tmp))


if __name__ == "__main__":
    unittest.main()
