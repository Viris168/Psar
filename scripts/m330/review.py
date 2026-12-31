"""Read-only reconciliation. Never dispatch, resume or modify evidence."""
import json
from statistics import median
import packet
from packet import D, require, stages


def review(d=packet):
    def read(name):
        return json.loads((d.OUT/name).read_bytes(),parse_float=D)

    cases, prior = d.prepare(assessing=True)
    manifest = read("execution-manifest.json")
    require(manifest["prior"]["attempts"] == prior["attempts"] and
            D(manifest["capUSD"]) == d.CEILING, "unexpected manifest")
    keys = manifest["attempts"]
    require(keys == [c["id"] for c in cases[:len(keys)]], "schedule mismatch")
    rows = [read("turns/"+key+".json") for key in keys]
    ledger = read("ledger-final.json")
    require(read("before.json") == read("after.json"), "snapshot mismatch")
    for r in rows:
        print(r["id"],r["status"],r.get("answer"))
    print("Pending",manifest["pending"],"manifest hold",manifest["heldUSD"])
    require(not manifest["pending"] and manifest["heldUSD"] == 0, "manual reconciliation required")
    require(ledger == [r["ledger"] for r in rows], "final ledger mismatch")
    total = d.check_prefix(rows,cases)
    require(total == D(manifest["settledUSD"]), "manifest cost mismatch")
    if len(rows)==16:
        require(read("checkpoints.json") == rows, "aggregate mismatch")
        require(read("summary.json") == json.loads(json.dumps(d.assess(rows),default=str),parse_float=D),
                "summary mismatch")
    print("Cost",total,"Exposure",prior["exposure"]+total,"Headroom",prior["headroom"]-total)
    print("Input / cached / output",*[sum(l[k+"_tokens"] for l in ledger) for k in ("input","cached","output")])
    for r in rows:
        l = r["ledger"]
        t = stages(r) if l["route"] != "LOCAL" else {}
        print('|',r["id"],'|',*(f'{v:.1f} |' for v in t.values()),f'{r["first_ms"]:.1f} |',
              f'{r["completion_ms"]:.1f} |',l["input_tokens"],'/',l["cached_tokens"],'/',l["output_tokens"],
              '|',l["estimated_usd"],'|')
    for group in (rows,rows[3:],rows[3:7],rows[7:11],rows[11:14],rows[14:]):
        if not group:
            continue
        print(group[0]["id"],group[-1]["id"],sum(r["first_ms"]<=3000 for r in group),
              median(r["first_ms"] for r in group))
        if group[0]["ledger"]["route"] != "LOCAL":
            print({k:median(stages(r)[k] for r in group) for k in stages(group[0])})


if __name__ == "__main__":
    review()
