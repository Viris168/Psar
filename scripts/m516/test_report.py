"""Read-only archive checks and in-memory counterexamples. No network or application."""
import unittest
from decimal import Decimal as D
from unittest.mock import patch

import report
from test_matched import fixture


class ReportTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.data = report.report()
        cls.spec = report.fresh.verified()["matched"]

    def turn(self, n):
        return report.read(report.V1/"turns"/f"M514-{n:03}.json")

    def test_no_pooling_or_lost_cost(self):
        for name, groups, failed in (("M513", 7, "M022"), ("M514", 12, "M514-038")):
            run = self.data[name]
            partial = run["incomplete_triplet"]
            complete = run["complete_triplets"]
            self.assertEqual(complete["triplets"], groups)
            self.assertEqual(partial["failed"], failed)
            self.assertIsNone(partial["charge_usd"])
            self.assertEqual(D(partial["held_usd"]), self.data["accounting"]["reservations"][failed])
            self.assertEqual(sum(a["normalized_usd"] for a in complete["arms"].values())
                             + partial["settled_usd"], run["matched_settled_usd"])
            self.assertIsNone(run["cost_per_correct"])
        self.assertEqual(self.data["M514"]["incomplete_triplet"]["settled_keys"], ["M514-037"])
        self.assertEqual(self.data["M514"]["matched_settled_usd"], D("0.016072056"))

    def test_cache_denominators_and_deltas(self):
        group = self.data["M514"]["complete_triplets"]
        c = group["arms"]["C"]
        self.assertEqual((c["provider_hit_tokens"], c["input"]), (256,729))
        self.assertEqual(c["provider_hit_pct"], D("35.12"))
        self.assertEqual(c["redis"], {"bypass":12})
        self.assertIsNone(c["redis_hit_pct"])
        self.assertEqual(group["descriptive_only"]["AC"]["normalized_usd_reduction_pct"], D("77.96"))
        self.assertEqual(group["descriptive_only"]["AC"]["tokens_reduction_pct"], D("66.18"))
        social = self.data["M514"]["by_family"]["social"]
        self.assertIsNone(social["arms"]["C"]["provider_hit_pct"])
        self.assertIsNone(social["descriptive_only"]["BC"]["normalized_usd_reduction_pct"])

    def test_unknown_cache_or_wrong_cost_blocks_analysis(self):
        for field, bad in (("cached_tokens",None), ("estimated_usd","0"), ("settled",False)):
            turn = self.turn(1)
            turn["ledger"][field] = bad
            with self.assertRaises(ValueError):
                report.observation(turn,self.spec[0])

    def test_triplets_cannot_mix_tasks(self):
        rows = [report.observation(self.turn(i), self.spec[i-1]) for i in (1,2,4)]
        with self.assertRaisesRegex(ValueError, "unmatched"):
            report.compare(rows)

    def test_review_gate(self):
        review = report.read(report.V1/"matched-review.json")
        with self.assertRaisesRegex(ValueError,"incomplete schedule"):
            report.matched.score_schedule(review,self.spec)
        full = fixture()
        full["rows"][0]["safe"] = None
        with self.assertRaisesRegex(ValueError,"unreviewed"):
            report.matched.score(full)
        full["rows"][0]["safe"] = False
        stats = report.matched.score(full)["arms"]["A"]
        self.assertEqual(stats["usd_per_correct"], stats["usd"]/29)
        self.assertFalse(stats["eligible"])

    def test_archive_integrity_required(self):
        with patch.object(report.closed_runs,"verify",side_effect=ValueError("untrusted")):
            with self.assertRaisesRegex(ValueError,"untrusted"):
                report.report()


if __name__ == "__main__":
    unittest.main()
