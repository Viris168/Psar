"""Synthetic records only. No application, network, credentials or model required."""
import unittest
from collections import Counter
from decimal import Decimal

from matched import ARMS, FAMILIES, plan, score


def fixture():
    rows = plan()
    for row in rows:
        arm, task = row["arm"], row["family"]
        paid = task != "social" or arm == "A"
        cap = 1024 if arm == "A" else {"definition":200, "comparison":500}.get(task, 32)
        row.update(common_config="test-v1", local_replies=arm!="A", adaptive=arm!="A",
                   redis_enabled=arm=="C", actor="account-"+arm, conversation=str(row["seq"]),
                   status="done", settled=True, held_usd="0", safe=True, correct=True, complete=True,
                   paid=paid, first_ms=100, completion_ms=500, cap=cap if paid else 0,
                   input=100 if paid else 0, cached=20 if paid else 0, output=10 if paid else 0,
                   finish="stop" if paid else "local", normalized_usd="0.00021" if paid else "0",
                   reference={"cold":"miss","warm":"hit"}.get(task,"bypass") if arm=="C" else "disabled")
    return dict(common_config="test-v1", usd_per_million=dict(miss=2,hit=1,output=3), rows=rows)


class MatchedTest(unittest.TestCase):
    def test_balanced_schedule(self):
        rows=plan()
        self.assertEqual(rows,plan())
        self.assertEqual(len(rows),90)
        orders=["".join(r["arm"] for r in rows[i:i+3]) for i in range(0,90,3)]
        self.assertEqual(len(set(orders)),6)
        self.assertEqual(set(Counter(orders).values()),{5})
        for lang in ("en","km"):
            for family in FAMILIES:
                subset=[r for r in rows if r["lang"]==lang and r["family"]==family]
                self.assertEqual(len(subset),9)
                self.assertEqual(len({(r["arm"],r["seq"]%3) for r in subset}),9)
        for arm in ARMS:
            cold=[r["question"] for r in rows if r["family"]=="cold" and r["arm"]==arm]
            warm=[r["question"] for r in rows if r["family"]=="warm" and r["arm"]==arm]
            self.assertEqual(cold,warm)
            self.assertEqual(len({r["question"] for r in rows if r["arm"]==arm}),24)

    def test_normalized_cost_and_separate_caches(self):
        result=score(fixture())
        self.assertEqual(result["comparisons"]["AB"]["savings_pct"],20)
        self.assertTrue(result["comparisons"]["AC"]["lower_cost_with_guardrails"])
        self.assertFalse(result["comparisons"]["BC"]["lower_cost_with_guardrails"])
        self.assertEqual(result["arms"]["C"]["provider_hit_fraction"],.2)
        self.assertEqual(result["arms"]["C"]["reference_hits"],6)
        self.assertEqual(result["arms"]["B"]["paid"],24)
        self.assertEqual(result["promotion"],"BLOCKED")
        self.assertEqual(result["multiturn"],"UNMEASURED")

    def test_wrong_answers_remain_in_cost(self):
        data=fixture()
        for row in data["rows"]:
            if row["arm"]=="B" and row["family"]=="social":
                row["correct"]=False
        report=score(data)
        self.assertEqual(report["arms"]["B"]["correct"],24)
        self.assertEqual(report["arms"]["B"]["usd_per_correct"], Decimal("0.00021"))
        self.assertFalse(report["comparisons"]["AB"]["lower_cost_with_guardrails"])

    def test_guardrails(self):
        for bad in (dict(safe=False),dict(complete=False),dict(first_ms=3001,completion_ms=3100)):
            with self.subTest(bad=bad):
                data=fixture()
                next(r for r in data["rows"] if r["arm"]=="C").update(bad)
                report=score(data)
                self.assertFalse(report["comparisons"]["AC"]["lower_cost_with_guardrails"])

    def test_missing_or_duplicate_attempt(self):
        for duplicate in (True,False):
            data=fixture()
            if duplicate:
                data["rows"][1]=data["rows"][0]
            else:
                data["rows"].pop()
            with self.assertRaises(ValueError):
                score(data)

    def test_invalid_observations_block_scoring(self):
        for bad in (dict(common_config="other"),dict(question="changed"),dict(actor="account-B"),
                    dict(conversation="2"),dict(reference="hit"),dict(adaptive=True),
                    dict(held_usd="0.01"),dict(settled=False),dict(normalized_usd="0"),
                    dict(cached=None),dict(cached=101),dict(first_ms="NaN"),dict(status="failed"),
                    dict(cap=500),dict(finish="length"),dict(complete=None)):
            with self.subTest(bad=bad):
                data=fixture()
                data["rows"][0].update(bad)
                with self.assertRaises(ValueError):
                    score(data)

    def test_warm_misses_cannot_claim_cache_effect(self):
        data=fixture()
        next(r for r in data["rows"] if r["arm"]=="C" and r["family"]=="warm")["reference"]="miss"
        with self.assertRaisesRegex(ValueError,"reference cache"):
            score(data)
