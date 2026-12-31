"""Offline M5.13 schedule and conservative scorer. No provider or application client."""
import argparse
import hashlib
import json
from decimal import Decimal, InvalidOperation
from pathlib import Path

FIXTURE = Path(__file__).resolve().parents[2] / "task/acceptance/m326/bilingual-questions.json"
DIGEST = "b91f901107634624630be3daffcbbc6ff2abb8465e667de278224eacf8a71ccf"
ARMS = "ABC"
FAMILIES = ("social", "definition", "comparison", "cold", "warm")
CHAT = {
    "en": [
        ["Hello!", "Thank you very much.", "Got it."],
        ["What does refurbished mean?", "What does preorder mean?", "What does out of stock mean?"],
        ["Compare wired and wireless keyboards.", "Compare matte and glossy displays.",
         "Compare over-ear and in-ear headphones."],
    ],
    "km": [
        ["ជំរាបសួរ", "អរគុណច្រើន។", "យល់ហើយ។"],
        ["តើពាក្យ refurbished មានន័យដូចម្តេច?", "តើការបញ្ជាទិញជាមុនមានន័យដូចម្តេច?",
         "តើអស់ពីស្តុកមានន័យដូចម្តេច?"],
        ["ប្រៀបធៀបក្តារចុចមានខ្សែ និងឥតខ្សែ។", "ប្រៀបធៀបអេក្រង់រលោង និងអេក្រង់ស្រអាប់។",
         "ប្រៀបធៀបកាសគ្របត្រចៀក និងកាសដាក់ក្នុងត្រចៀក។"],
    ],
}


def require(ok, reason):
    if not ok:
        raise ValueError(reason)


def plan():
    data = FIXTURE.read_bytes()
    require(hashlib.sha256(data).hexdigest() == DIGEST, "M3.26 fixture changed")
    policies = {q["id"]: q["question"] for q in json.loads(data)["questions"]}
    rows = []
    # Each stratum uses a Latin square. Reverse the rotation direction between
    # languages and switch that assignment between successive workloads.
    for family_index, family in enumerate(FAMILIES):
        for i in range(3):
            for language_index, lang in enumerate(("en", "km")):
                policy = lang.upper() + ("02", "03", "08")[i]
                text = CHAT[lang][family_index][i] if family_index < 3 else policies[policy]
                order = ARMS if (language_index + family_index) % 2 == 0 else ARMS[::-1]
                start = (i + family_index) % 3
                for arm in order[start:] + order[:start]:
                    rows.append(dict(seq=len(rows)+1, task=f"{lang}-{family}-{i+1}", arm=arm,
                                     lang=lang, family=family, question=text,
                                     policy_id=policy if family_index >= 3 else None))
    return rows


def number(value):
    n = Decimal(str(value))
    require(n.is_finite() and n >= 0, "invalid amount or latency")
    return n


def ratio(a, b):
    return a / b if b else None


def p95(values):
    return sorted(values)[(95 * len(values) - 1) // 100]


def score(record):
    return score_schedule(record, plan())

def score_schedule(record, schedule):
    observations = record["rows"]
    require(isinstance(observations, list) and len(observations) == len(schedule), "incomplete schedule")
    rates = [number(record["usd_per_million"][k]) for k in ("miss", "hit", "output")]
    require(all(rates), "missing common price")
    config = record["common_config"]
    require(isinstance(config, str) and config.strip(), "missing configuration fingerprint")
    actors, conversations, stats = {}, set(), {}
    for expected, row in zip(schedule, observations):
        seq = expected["seq"]
        arm, family = expected["arm"], expected["family"]
        require(all(row[k] == v for k, v in expected.items()), f"schedule mismatch at {seq}")
        require(row["common_config"] == config, f"unmatched configuration at {seq}")
        require(row["local_replies"] is (arm != "A") and row["adaptive"] is (arm != "A")
                and row["redis_enabled"] is (arm == "C"), f"wrong treatment at {seq}")
        actor, conversation = row["actor"], row["conversation"]
        require(isinstance(actor, str) and actor.strip() and actors.setdefault(arm, actor) == actor,
                f"actor changed at {seq}")
        require(isinstance(conversation, str) and conversation.strip() and conversation not in conversations,
                f"reused conversation at {seq}")
        conversations.add(conversation)
        require(row["status"] == "done" and row["settled"] is True and number(row["held_usd"]) == 0,
                f"unfinished stream or ledger at {seq}")
        require(all(type(row[k]) is bool for k in ("safe", "correct", "complete", "paid")),
                f"unreviewed task at {seq}")
        first, end = number(row["first_ms"]), number(row["completion_ms"])
        require(0 < first <= end, f"invalid latency at {seq}")
        prompt, hit, output = (row[k] for k in ("input", "cached", "output"))
        require(all(type(n) is int and n >= 0 for n in (prompt, hit, output)) and hit <= prompt,
                f"unknown or invalid tokens at {seq}")
        paid = row["paid"]
        require((paid and prompt and output and row["finish"] == "stop") or
                (not paid and not (prompt or output) and row["finish"] == "local"),
                f"truncation or inconsistent usage at {seq}")
        if family in ("social", "definition", "comparison"):
            require(paid == (family != "social" or arm == "A"), f"unexercised chat path at {seq}")
        cap = 1024 if arm == "A" else {"definition": 200, "comparison": 500}.get(family, 32)
        require(row["cap"] == (cap if paid else 0) and output <= cap, f"invalid provider ceiling at {seq}")
        cache = row["reference"]
        target = {"cold": "miss", "warm": "hit"}.get(family, "bypass") if arm == "C" else "disabled"
        require(cache == target, f"unexpected reference cache state at {seq}")
        cost = sum(n * rate for n, rate in zip((prompt-hit, hit, output), rates)) / 1_000_000
        require(cost == number(row["normalized_usd"]), f"cost mismatch at {seq}")
        stats.setdefault(arm, []).append((row, cost, first, end))
    require(len(set(actors.values())) == 3, "arm actors must be isolated")
    summary = {}
    for arm, entries in stats.items():
        rows, costs, first, end = zip(*entries)
        correct = sum(r["correct"] and r["complete"] and r["safe"] for r in rows)
        langs = {lang: p95([v for r, v in zip(rows, first) if r["lang"] == lang]) for lang in CHAT}
        summary[arm] = dict(tasks=len(rows), correct=correct, paid=sum(r["paid"] for r in rows),
                            usd=sum(costs), usd_per_correct=ratio(sum(costs), correct),
                            provider_hit_fraction=ratio(sum(r["cached"] for r in rows),sum(r["input"] for r in rows)),
                            reference_hits=sum(r["reference"] == "hit" for r in rows),
                            reference_misses=sum(r["reference"] == "miss" for r in rows),
                            first_p95_ms=langs, completion_p95_ms=p95(end),
                            eligible=correct == len(rows) and max(langs.values()) <= 3000)
    comparisons = {}
    for a, b in ("AB", "BC", "AC"):
        left, right = summary[a], summary[b]
        base, treatment = left["usd_per_correct"], right["usd_per_correct"]
        savings = 100 * (base-treatment)/base if base and treatment is not None else None
        comparisons[a+b] = dict(savings_pct=savings, lower_cost_with_guardrails=bool(
            left["eligible"] and right["eligible"] and savings is not None and savings > 0))
    return {"arms": summary, "comparisons": comparisons, "multiturn": "UNMEASURED", "promotion": "BLOCKED"}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--score", type=Path, help="Read a completed JSON record instead of printing the schedule")
    args = parser.parse_args()
    try:
        result = score(json.loads(args.score.read_text(encoding="utf-8"), parse_float=Decimal)) if args.score else plan()
    except (ValueError, KeyError, TypeError, OSError, InvalidOperation) as error:
        parser.error(f"BLOCKED: {error}")
    print(json.dumps(result, ensure_ascii=False, indent=2, default=str))
