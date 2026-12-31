"""Read-only M5.16 diagnostics. Never pool runs, impute missing usage or authorize spending."""
import json
import sys
from collections import Counter
from decimal import Decimal as D
from pathlib import Path

import closed_runs

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "m513"))
import fresh
import matched
from matched import require

PRICE = "dsv4pro-peak-20261229:1.32:0.044:3.96"
MISS, HIT, OUTPUT = map(D, PRICE.split(":")[1:])
V1 = fresh.OLD.parent / "m328-m514-v1"


def read(path):
    return json.loads(path.read_bytes(), parse_float=D)


def percent(n, d):
    return (D(n) * 100 / d).quantize(D("0.01")) if d else None


def observation(turn, spec):
    """Validate a settled matched chat turn, retaining zeros only for verified local replies."""
    ledger, trace = turn["ledger"], turn["trace"]
    require(turn["status"] == "done" and ledger["status"] == "SUCCESS"
            and ledger["settled"] is True, "unsettled task")
    prompt, cached, out = (ledger[k+"_tokens"] for k in ("input", "cached", "output"))
    require(all(type(n) is int and n >= 0 for n in (prompt, cached, out))
            and cached <= prompt, "missing or invalid provider counts")
    paid = ledger["route"] == "DEFAULT"
    calls = [e["provider"] for e in trace if "provider" in e]
    usage = [e["usage"] for e in trace if "usage" in e]
    finish = [e["finish"] for e in trace if "finish" in e]
    arm, family = spec["arm"], spec["family"]
    if family in ("social", "definition", "comparison"):
        require(paid == (family != "social" or arm == "A"), "unexpected chat path")
    if paid:
        cap = 1024 if arm == "A" else {"definition":200, "comparison":500}.get(family, 32)
        require(ledger["price_snapshot"] == PRICE and ledger["model"] == "deepseek-v4-pro"
                and calls == [{"cap":cap, "model":ledger["model"]}]
                and prompt and 0 < out <= cap and finish == ["stop"]
                and usage == [dict(input=prompt, cached=cached, uncached=prompt-cached,
                                   output=out, total=prompt+out)], "unverified provider usage")
    else:
        require(ledger["route"] == "LOCAL" and ledger["model"] == "local"
                and not (calls or usage or finish or prompt or cached or out), "invalid local bypass")
    usd = ((prompt-cached)*MISS + cached*HIT + out*OUTPUT) / 1_000_000
    require(usd == D(ledger["estimated_usd"]) <= D(ledger["reserved_usd"]), "cost mismatch")
    retrieval = [e["retrieval"] for e in trace if "retrieval" in e]
    state = "disabled" if arm != "C" else "bypass"
    if arm == "C" and retrieval:
        require(len(retrieval) == 1, "ambiguous reference cache")
        event = retrieval[0]
        state = {(1, 0):"hit", (0, 1):"miss"}.get((event["rh"], event["rm"]), "unknown")
    require(state != "unknown" and (state in ("hit","miss")) ==
            (arm == "C" and family in ("cold","warm")), "unverified Redis state")
    return dict(arm=arm, task=spec["task"], family=family, paid=paid, prompt=prompt, cached=cached,
                output=out, usd=usd, redis=state, first_ms=turn["first_ms"])


def arm_totals(rows):
    prompt = sum(r["prompt"] for r in rows)
    cached = sum(r["cached"] for r in rows)
    output = sum(r["output"] for r in rows)
    states = Counter(r["redis"] for r in rows)
    return dict(tasks=len(rows), provider_calls=sum(r["paid"] for r in rows),
                input=prompt, output=output, tokens=prompt+output,
                provider_hit_tokens=cached, provider_miss_tokens=prompt-cached,
                provider_hit_pct=percent(cached, prompt),
                cache_discount_usd=cached*(MISS-HIT)/1_000_000,
                redis=dict(states), redis_hit_pct=percent(states["hit"],states["hit"]+states["miss"]),
                normalized_usd=sum(r["usd"] for r in rows),
                first_p95_ms=matched.p95([r["first_ms"] for r in rows]))


def compare(rows):
    require(len(rows) and len(rows)%3 == 0, "complete triplets required")
    for start in range(0,len(rows),3):
        group = rows[start:start+3]
        require(sorted(r["arm"] for r in group) == list("ABC") and len({r["task"] for r in group}) == 1,
                "unmatched task or missing arm")
    arms = {a:arm_totals([r for r in rows if r["arm"] == a]) for a in "ABC"}
    deltas = {}
    for a,b in ("AB","BC","AC"):
        left,right = arms[a],arms[b]
        deltas[a+b] = {key+"_reduction_pct":percent(left[key]-right[key], left[key])
                       for key in ("tokens","normalized_usd")}
    return dict(triplets=len(rows)//3, arms=arms, descriptive_only=deltas)


def archive(path, schedule):
    keys = [k for k in closed_runs.POSITIONS[path.name] if k.startswith("M")]
    manifest = read(path/"execution-manifest.json")
    require([k for k in manifest["attempts"] if k.startswith("M")] == keys
            and manifest["pending"] == keys[-1], "unexpected matched prefix")
    rows, identities, conversations = [], set(), set()
    for key, spec in zip(keys, schedule[:len(keys)], strict=True):
        t = read(path/"turns"/(key+".json"))
        l = t["ledger"]
        require(t["id"] == key and all(t[field] == spec[field] for field in ("arm","lang","question"))
                and t["conversation"] not in conversations and l["id"] not in identities,
                "schedule or identity mismatch")
        conversations.add(t["conversation"])
        identities.add(l["id"])
        if key == keys[-1]:
            require(l["settled"] is False and l["status"] == "FAILED" and t["status"] != "done"
                    and l["estimated_usd"] is None and D(l["reserved_usd"]) == D(manifest["heldUSD"]) > 0,
                    "unexpected unresolved position")
            break
        rows.append(observation(t, spec))
    n = len(rows) // 3 * 3
    complete = rows[:n]
    return dict(attempted=len(keys), settled=len(rows), unattempted=len(schedule)-len(keys),
                matched_settled_usd=sum(r["usd"] for r in rows),
                incomplete_triplet=dict(settled_keys=keys[n:-1], settled_usd=sum((r["usd"] for r in rows[n:]),D(0)),
                                        failed=keys[-1], held_usd=manifest["heldUSD"], charge_usd=None),
                complete_triplets=compare(complete),
                by_family={f: compare([r for r in complete if r["family"] == f])
                           for f in matched.FAMILIES if any(r["family"] == f for r in complete)},
                cost_per_correct=None, score="BLOCKED: incomplete schedule and no independent review")


def report():
    return dict(basis="Peak price estimates on complete triplets only. No causal or billing inference.",
                accounting=closed_runs.verify(), promotion="BLOCKED", history="UNMEASURED",
                M513=archive(fresh.OLD, matched.plan()),
                M514=archive(V1, fresh.verified()["matched"]))


if __name__ == "__main__":
    print(json.dumps(report(), default=str, indent=2))
