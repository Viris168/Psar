"""Offline six-turn diagnostic preparation and evidence validation. No submission mode."""
import argparse
from decimal import Decimal as D
from hashlib import sha256
import json
from pathlib import Path
import sys

ROOT = Path(__file__).resolve().parents[2]
sys.path[:0] = [str(ROOT / "scripts" / module) for module in ("m514", "m516")]
import closed_runs
import live
from matched import require

PROMPTS = ROOT / "backend/src/test/resources/m329-diagnostic.json"
GUARD = ROOT / "task/acceptance/m329-diagnostic/guard.sql"
DIGEST = "be6f96dc6ea57a9bbd48a9e9e85ca4779b2b0e3d26d4a18acb94effbfa0da2d8"
CEILING = D("0.039267360")
ACTORS = (1, 1, 1, 3, 4, 2)


def reserve(cap):
    return D(8192 * 1320 + cap * 3960) / 10**9 if cap else D(0)


def historical():
    for p in closed_runs.ROOT.glob("*/turns/*.json"):
        if p.parents[1].name != "m329-diagnostic":
            yield json.loads(p.read_bytes())


def prepare(*, assessing=False):
    require(assessing or not (closed_runs.ROOT / "m329-diagnostic").exists(),
            "diagnostic evidence exists, no replay")
    audit = closed_runs.verify()
    raw = PROMPTS.read_bytes()
    require(sha256(raw).hexdigest() == DIGEST, "diagnostic questions changed")
    require(sha256(GUARD.read_bytes()).hexdigest() == "9ae329015b223190b8cba193d277addc864d446857f14b9583ed87526ac0f98c", "guard changed")
    cases = json.loads(raw)
    normalize = live.fresh.normalized
    previous = {normalize(t["question"]) for t in historical()}
    questions = {normalize(q["question"]) for q in cases}
    require(len(questions) == len(cases) == 6 and not questions & previous, "duplicate or prior prompt")
    require(sum(reserve(q["cap"]) for q in cases) == CEILING <= audit["headroom"], "budget mismatch")
    return cases, audit


def check_prefix(rows, cases):
    require(1 <= len(rows) <= 6, "invalid diagnostic length")
    require(all(len({r[field] for r in rows}) == len(rows) for field in ("conversation", "client")),
            "duplicate client or conversation")
    forbidden = {value for t in historical() for value in
                 (t.get("client"), t.get("conversation"), (t.get("ledger") or {}).get("id"))}
    require(not any({r["client"], r["conversation"], r["ledger"]["id"]} & forbidden for r in rows),
            "prior identity reused")
    total = live.check_budget([r["ledger"] for r in rows], len(rows), CEILING)
    for q, actor, r in zip(cases[:len(rows)], ACTORS[:len(rows)], rows, strict=True):
        require(all(q[k] == r[k] for k in ("id", "question", "arm", "lang")), "schedule mismatch")
        require(0 < r["first_ms"] <= r["completion_ms"] and r["answer"].strip(), "invalid timing or answer")
        ledger = r["ledger"]
        require(r["actor"] == ledger["user_id"] == actor and ledger["conversation_id"] == r["conversation"],
                "wrong actor or conversation")
        cap = q["cap"]
        require(D(ledger["reserved_usd"]) == reserve(cap), "reservation mismatch")
        live.validate(dict(r, ledger=dict(ledger, estimated_usd=D(ledger["estimated_usd"]))), bool(cap))
        if cap:
            provider, = [e["provider"] for e in r["trace"] if "provider" in e]
            require(provider["cap"] == cap, "unexpected output limit")
        else:
            refs = [f'{c["title"]}#{c["page"]}' for c in r["citations"]]
            require(refs == [q["page"]] and any(q["page"] in e.get("ranked", [])[:5] for e in r["trace"]),
                    "missing or wrong policy evidence")
    return total


def assess(rows):
    cases, audit = prepare(assessing=True)
    require(len(rows) == 6, "incomplete diagnostic")
    total = check_prefix(rows, cases)
    return dict(estimated_usd=total, exposure=audit["exposure"] + total,
                first_ms={r["id"]:r["first_ms"] for r in rows},
                local_within_target=all(r["first_ms"] <= 3000 for r in rows[:3]),
                generated_within_target=all(r["first_ms"] <= 3000 for r in rows[3:]),
                review="REQUIRED", promotion="BLOCKED")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--assess", type=Path, help="ordered JSON array of six sanitized checkpoints")
    args = parser.parse_args()
    if args.assess:
        result = assess(json.loads(args.assess.read_bytes(), parse_float=D))
    else:
        cases, audit = prepare()
        result = dict(accounting=audit, proposed_limit=CEILING, submissions=0,
                      positions=[dict(id=q["id"], arm=q["arm"], lang=q["lang"], cap=q["cap"],
                                      maximum_usd=reserve(q["cap"])) for q in cases])
    print(json.dumps(result, default=str, indent=2))
