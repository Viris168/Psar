"""Read-only preparation for M3.31. No provider transport or credentials."""
from pathlib import Path
from hashlib import sha256
import json
import sys

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT/"scripts/m330"))
import packet as previous
sys.path.insert(0, str(ROOT/"scripts"))
from packet import stages, D, require, live, closed_runs, reserve, GUARD, CEILING, ACTORS

OUT = closed_runs.ROOT/"m331-diagnostic"
PROMPTS = ROOT/"backend/src/test/resources/m331-diagnostic.json"
DIGEST = "6b52483a4f10037d61e6787b73c6bce02ab43578a45c1abd802061b30c6759e4"


def historical():
    for p in closed_runs.ROOT.glob("*/turns/*.json"):
        if p.parents[1] != OUT:
            yield json.loads(p.read_bytes())


def prepare(*, assessing=False):
    require(assessing or not OUT.exists(), "diagnostic closed, no replay")
    require(closed_runs.fingerprint(previous.OUT) ==
            "fb3543ba7030366db9b7d24c06b5313974a5d8a3d6e9c010b4a48ca210ffbabc", "M330 changed")
    baseline, audit = previous.prepare(assessing=True)
    rows = json.loads((previous.OUT/"ledger-final.json").read_bytes())
    extra = live.check_budget(rows, 16, CEILING)
    require(extra == D("0.008228968"), "M330 cost changed")
    audit["attempts"] += len(rows)
    audit["settled_estimates"] += extra
    audit["exposure"] += extra
    audit["headroom"] -= extra
    raw = PROMPTS.read_bytes()
    require(sha256(raw).hexdigest() == DIGEST, "schedule changed")
    cases = json.loads(raw)
    for i,(case,old) in enumerate(zip(cases,baseline,strict=True),1):
        require(case == dict(old,id=f"D331-{i:02}",question=case["question"]), "route or fixture changed")
    normalize = live.fresh.normalized
    questions = {normalize(c["question"]) for c in cases}
    require(len(questions)==16 and questions.isdisjoint(normalize(t["question"]) for t in historical()),
            "duplicate or prior prompt")
    require(sum(reserve(c["cap"]) for c in cases) == D("0.159186720") <= CEILING <= audit["headroom"],
            "budget mismatch")
    return cases, audit


def check_prefix(rows, cases):
    return previous.check_prefix(rows, cases, archive=historical())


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


if __name__ == "__main__":
    cases, audit = prepare()
    print(json.dumps(dict(prior=audit, questions=len(cases), maximum=sum(reserve(c["cap"]) for c in cases),
                          submissions=0), default=str, indent=2))
