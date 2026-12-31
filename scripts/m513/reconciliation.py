"""Read-only cross-check. No caller-supplied dollar amount can release a reservation."""
from decimal import Decimal
import json
from datetime import datetime, timedelta
from fresh import HERE, OLD, verified, matched


def audit():
    verified()
    attempts = json.loads((OLD/"execution-manifest.json").read_bytes())["attempts"]
    rows = [json.loads(line,parse_float=Decimal) for line in (OLD/"ledger-final.jsonl").read_text().splitlines()]
    matched.require(len({r["id"] for r in rows}) == 37, "ledger identity mismatch")
    for key, row in zip(attempts, rows, strict=True):
        checkpoint = json.loads((OLD/"turns"/(key+".json")).read_bytes(),parse_float=Decimal)
        matched.require(checkpoint["ledger"]["id"] == row["id"] and
                        checkpoint["conversation"] == row["conversation_id"], "wrong attempt")
        matched.require(row["settled"] == (key != "M022"), "changed settlement state")
    last = rows[-1]
    matched.require(attempts[-1]=="M022" and last["status"]=="FAILED" and
                    last["estimated_usd"] is None, "unexpected checkpoint")
    settled = sum(r["estimated_usd"] for r in rows[:-1])
    held = last["reserved_usd"]
    matched.require(settled == Decimal("0.006620240") and held == Decimal("0.011605440"), "changed exposure")
    return dict(attempts=len(rows), model=last["model"], utc=checkpoint["utc"], ledger_id=last["id"],
                settled_estimates=settled, held=held, exposure=settled+held,
                provisional_headroom=Decimal("0.50")-settled-held, provider_charge=None,
                admission="BLOCKED_PENDING_PROVIDER_EVIDENCE")


def reconcile(hour):
    result = audit()
    require = matched.require
    start = datetime.fromisoformat(hour["start"])
    end = start + timedelta(hours=1)
    require(start <= datetime.fromisoformat(result["utc"]) < end and
            hour["model"] == result["model"], "wrong window or model")
    calls = []
    for path in OLD.parent.glob("*/turns/*.json"):
        turn = json.loads(path.read_bytes(), parse_float=Decimal)
        ledger = turn.get("ledger") or {}
        if ledger.get("model") == hour["model"] and start <= datetime.fromisoformat(turn["utc"]) < end:
            calls.append(ledger)
    require(len(calls) == len({r["id"] for r in calls}) == hour["requests"] == 15,
            "provider and archive counts differ")
    require([r["id"] for r in calls if not r["settled"]] == [result["ledger_id"]],
            "cannot isolate M022")
    known = [r for r in calls if r["settled"]]
    hit = sum(r["cached_tokens"] for r in known)
    miss = sum(r["input_tokens"] for r in known) - hit
    output = sum(r["output_tokens"] for r in known)
    delta = (hour["input_miss"] - miss, hour["input_hit"] - hit, hour["output"] - output)
    require(sum(delta) + hit + miss + output == hour["total"] and min(delta) >= 0
            and 0 < delta[2] <= 200 and 0 < sum(delta[:2]) <= 8192, "invalid residual")
    require({r["price_snapshot"] for r in calls} == {"dsv4pro-peak-20261229:1.32:0.044:3.96"},
            "mixed or changed price snapshot")
    # The whole interval is off-peak. Never apply this historical rate to a different hour.
    require(start == datetime.fromisoformat("2026-12-30T10:00:00+00:00") and
            hour["model"] == "deepseek-v4-pro", "unverified pricing window")
    require(all(type(hour[k]) is int for k in ("input_miss","input_hit","output","total","requests")),
            "expected integer usage")
    def price(tokens, rates):
        return sum(n * Decimal(rate) for n, rate in zip(tokens, rates, strict=True)) / 1000000

    peak = ("1.32", "0.044", "3.96")
    off_peak = ("0.66", "0.022", "1.98")
    known_tokens = (miss, hit, output)
    require(price(known_tokens, peak) == result["settled_estimates"], "archive price mismatch")
    require(price(delta, peak) <= result["held"], "estimate exceeds reserve")
    estimate = price(delta, off_peak)
    total = price(known_tokens, off_peak) + estimate
    require(total == price((hour["input_miss"], hour["input_hit"], hour["output"]), off_peak),
            "hourly cost mismatch")
    result.update(usage_basis="hourly residual, conditional on all 15 requests matching",
                  pricing_source="https://api-docs.deepseek.com/quick_start/pricing/",
                  pricing_window="off-peak", uncached_input=delta[0], cached_input=delta[1],
                  output=delta[2], m022_estimate=estimate, run_estimate=total,
                  archived_peak_m022_estimate=price(delta, peak),
                  archived_peak_run_estimate=result["settled_estimates"] + price(delta, peak),
                  admission="CONSERVATIVE_HOLD_RETAINED_V1_ONLY")
    require(result["held"] == Decimal("0.011605440") and
            result["provisional_headroom"] == Decimal("0.481774320"), "carry mismatch")
    return result


if __name__ == "__main__":
    print(json.dumps(reconcile(json.loads((HERE/"m022-hour.json").read_bytes())), default=str, indent=2))

