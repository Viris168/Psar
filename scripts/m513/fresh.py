"""Offline preparation and scoring only. No credentials, provider calls or authority to spend."""
import argparse
import hashlib
import json
import unicodedata
from decimal import Decimal
from pathlib import Path
import matched

ROOT = matched.FIXTURE.parents[3]
HERE = ROOT / "task/acceptance/m328-v1"
OLD = ROOT / "task/evidence/phase11-live-acceptance/20261230T100620Z"


def lines(name):
    return (HERE / name).read_text(encoding="utf-8").splitlines()


def normalized(text):
    return " ".join(unicodedata.normalize("NFC", text).casefold().split()).rstrip(".!។? ")


def prepare():
    pairs = matched.plan()  # checks corpus hash and preserves balanced execution order
    corpus = json.loads(matched.FIXTURE.read_bytes())
    labels = {q["id"]: q for q in corpus["questions"]}
    km = []
    for i, prompt in enumerate(lines("khmer.txt"), 1):
        case = dict(labels[f"KM{i:02}"], id=f"K328-{i:02}", question=prompt)
        if i == 6:
            case["expected"] = "Six elapsed, five remaining of eleven days from receipt. Timing only."
        if i == 7:
            case["expected"] = "27 days from Oct 29 to Nov 25, three days late against 24."
        km.append(case)
    prompts = [line.split("\t") for line in lines("pairs.tsv")]
    matched.require(len(prompts) == 12 and all(len(p)==2 for p in prompts), "pair fixture")
    for row in pairs:
        offset = min(matched.FAMILIES.index(row["family"]), 3) * 3
        index = offset + int(row["task"][-1]) - 1
        row["question"] = prompts[index][row["lang"] == "km"]
        row["task"] = "v1-" + row["task"]
    history = []
    source = lines("history.tsv")
    for i, line in enumerate(source + source[-2:], 1):
        lang, text, grade = line.split("\t")
        label = labels[grade] if i > 8 else {"expected":grade, "requiredPages":[]}
        history.append(dict(label, id=f"H514-{i:02}", lang=lang, question=text,
                            conversation="v1-history", arm="C"))
    matched.require((len(km), sum(q["abstain"] for q in km),len(pairs),len(history)) ==
                    (15,4,90,12), "wrong schedule size")
    closed = json.loads((OLD/"execution-manifest.json").read_bytes())["attempts"]
    matched.require(len(set(closed)) == 37, "incomplete old manifest")
    previous = {normalized(json.loads((OLD/"turns"/(key+".json")).read_bytes())["question"])
                for key in closed}
    current = {normalized(q["question"]) for q in km + pairs + history}
    matched.require(len(current)==49 and "" not in current and not current & previous, "reused prompt")
    return dict(version="m328-m514-v1", khmer=km, matched=pairs, history=history,
                policy_keys={r["policy_id"]:labels[r["policy_id"]] for r in pairs if r["policy_id"]})


def digest(data):
    return hashlib.sha256(json.dumps(data, sort_keys=True).encode()).hexdigest()


def verified():
    data = prepare()
    matched.require(lines("schedule.sha256") == [digest(data)], "schedule changed")
    return data


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--score",type=Path)
    parser.add_argument("--print-plan",action="store_true")
    args = parser.parse_args()
    plan = verified()
    if args.score:
        record = json.loads(args.score.read_text(), parse_float=Decimal)
        print(json.dumps(matched.score_schedule(record, plan["matched"]), default=str, indent=2))
    elif args.print_plan:
        print(json.dumps(plan,ensure_ascii=False,indent=2))
    else:
        print("Frozen m328-m514-v1: 15 Khmer, 90 matched, 12 history. Sent 0.")
