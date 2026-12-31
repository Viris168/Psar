import json
import unittest
from decimal import Decimal
from reconciliation import HERE, reconcile


class HourlyTest(unittest.TestCase):
    hour = json.loads((HERE/"m022-hour.json").read_bytes())

    def test_residual_and_floor(self):
        r = reconcile(self.hour)
        self.assertEqual((r["uncached_input"], r["cached_input"], r["output"]), (118, 0, 200))
        self.assertEqual(r["m022_estimate"], Decimal("0.000473880"))
        self.assertEqual(r["run_estimate"], Decimal("0.003784000"))
        self.assertEqual(r["archived_peak_m022_estimate"], Decimal("0.000947760"))
        self.assertEqual(r["archived_peak_run_estimate"], Decimal("0.007568000"))
        self.assertIsNone(r["provider_charge"])
        self.assertEqual(r["provisional_headroom"], Decimal("0.481774320"))
        self.assertEqual(r["exposure"] + r["provisional_headroom"], Decimal("0.50"))

    def test_inconsistent_or_ambiguous(self):
        for patch in (dict(start="2026-12-30T09:30:00+00:00"), dict(input_hit=640.0), dict(requests=16), dict(input_hit=639, total=3709), dict(output=1322,total=3711),
                      dict(total=3711), dict(model="other"), dict(start="2026-12-30T16:00:00+07:00")):
            with self.subTest(patch=patch), self.assertRaises(ValueError):
                reconcile(self.hour | patch)
