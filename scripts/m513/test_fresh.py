import unittest
from unittest.mock import patch
import fresh
import matched
import test_history_probe
import test_matched


class FreshTest(test_history_probe.HistoryProbeTest):
    conversation = "v1-history"
    def setUp(self):
        self.data = fresh.verified()
        self.turns = self.data["history"]
        self.pairs = self.data["matched"][::3]

    def test_frozen_history_and_limits(self):
        self.assertEqual(len(self.turns),12)
        self.assertEqual(len(self.pairs),30)
        self.assertEqual(self.data["khmer"][-1]["requiredPages"],["pro.pdf#4"])
        for cold, warm in zip(self.pairs[18:24], self.pairs[24:],strict=True):
            self.assertEqual(cold["question"],warm["question"])
            self.assertEqual(cold["policy_id"],warm["policy_id"])

    def test_scoring_rejects_old_schedule(self):
        with self.assertRaises(ValueError):
            matched.score_schedule(test_matched.fixture(),self.data["matched"])
        record = test_matched.fixture()
        for row, spec in zip(record["rows"], self.data["matched"], strict=True):
            row.update(spec)
        result = matched.score_schedule(record,self.data["matched"])
        self.assertEqual(result["arms"]["A"]["tasks"],30)
        self.assertEqual(result["promotion"],"BLOCKED")

    def test_old_prompt_blocked(self):
        orig = fresh.lines
        def collision(name):
            rows = orig(name)
            if name == "pairs.tsv":
                rows[0] = "HELLO.\tសួស្តី!"
            return rows
        with patch.object(fresh,"lines",collision), self.assertRaisesRegex(ValueError,"reused prompt"):
            fresh.prepare()
