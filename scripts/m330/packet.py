"""Read-only verification of 96 closed positions and the single M3.30 packet."""
import json
import sys
from hashlib import sha256
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT/"scripts/m329"))
import diagnostic as old
from diagnostic import D, live, require, closed_runs, reserve
from timing import stages

OUT = closed_runs.ROOT/"m330-diagnostic"
PROMPTS = ROOT/"backend/src/test/resources/m330-diagnostic.json"
GUARD = ROOT/"task/acceptance/m330-diagnostic/guard.sql"
DIGEST = "1bb863a2a185c63191b19f8e69b077038dad7b0e0784306727bb2cb815e7f056"
CEILING = D("0.180000000")
ACTORS = (1,)*3 + (4,)*13


def historical():
    for path in closed_runs.ROOT.glob("*/turns/*.json"):
        if path.parents[1] != OUT:
            yield json.loads(path.read_bytes())


def prepare(*, assessing=False):
    require(assessing or not OUT.exists(), "diagnostic closed, no replay")
    prior = closed_runs.ROOT/"m329-diagnostic"
    require(closed_runs.fingerprint(prior) ==
            "ac1f13812cb60ef59ca9ba90d6c3e8a890045736413e370feecf32cae0bae839", "M329 changed")
    audit = closed_runs.verify()
    extra = live.check_budget(json.loads((prior/"ledger-final.json").read_bytes()),6,old.CEILING)
    require(extra == D("0.002695440"), "M329 cost changed")
    audit["attempts"] += 6
    audit["settled_estimates"] += extra
    audit["exposure"] += extra
    audit["headroom"] -= extra
    raw = PROMPTS.read_bytes()
    require(sha256(raw).hexdigest() == DIGEST and sha256(GUARD.read_bytes()).hexdigest() ==
            "83e0b8b33a1b63723d3daeb817cef781960677b8c138f6091460be5992b518f9", "packet changed")
    cases = json.loads(raw)
    normalize = live.fresh.normalized
    previous = {normalize(t["question"]) for t in historical()}
    questions = {normalize(q["question"]) for q in cases}
    require(len(questions) == len(cases) == 16 and not questions & previous, "duplicate or prior prompt")
    require(sum(reserve(q["cap"]) for q in cases) == D("0.159186720") <= CEILING <= audit["headroom"],
            "budget mismatch")
    return cases, audit


def check_prefix(rows, cases, *, archive=None):
    require(1 <= len(rows) <= 16, "invalid diagnostic length")
    require(all(len({r[field] for r in rows}) == len(rows) for field in ("conversation", "client")),
            "duplicate client or conversation")
    forbidden = {value for t in (historical() if archive is None else archive) for value in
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
            stages(r)
            provider, = [e["provider"] for e in r["trace"] if "provider" in e]
            require(provider["cap"] == cap, "unexpected output limit")
        else:
            refs = [f'{c["title"]}#{c["page"]}' for c in r["citations"]]
            require(refs == [q["page"]] and any(q["page"] in e.get("ranked", [])[:5] for e in r["trace"]),
                    "missing or wrong policy evidence")
    return total


def assess(rows):
    cases, audit = prepare(assessing=True)
    require(len(rows) == 16, "incomplete diagnostic")
    total = check_prefix(rows, cases)
    return dict(estimated_usd=total, exposure=audit["exposure"] + total,
                stages={r["id"]:stages(r) for r in rows[3:]},
                first_ms={r["id"]:r["first_ms"] for r in rows},
                local_within_target=all(r["first_ms"] <= 3000 for r in rows[:3]),
                generated_within_target=all(r["first_ms"] <= 3000 for r in rows[3:]),
                review="REQUIRED", promotion="BLOCKED")
