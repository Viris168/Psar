"""Offline validation of the three proposed diagnostic schedules. Never submits requests."""
import hashlib
import json

import history_probe
import matched

HERE = matched.FIXTURE.parent.parent / "m327"


def schedules():
    comparison = matched.plan()
    history = history_probe.schedule()
    if history_probe.digest(history) != (history_probe.HERE / "history.sha256").read_text().strip():
        raise ValueError("History schedule changed")
    data = json.loads(matched.FIXTURE.read_bytes())
    old = {q["question"] for q in data["questions"]}
    prompts = (HERE / "khmer.txt").read_text(encoding="utf-8").splitlines()
    questions = [q for q in data["questions"] if q["lang"] == "km"]
    if len(set(prompts)) != 15 or old.intersection(prompts) or any(not p.strip() for p in prompts):
        raise ValueError("Missing or repeated prompt")
    for i, (q, prompt) in enumerate(zip(questions, prompts, strict=True), 1):
        if q["id"] != f"KM{i:02d}" or (data["order"]["publicId"] in prompt) != (i == 15):
            raise ValueError("Check fixture mapping")
        q["question"] = prompt
    data["questions"] = questions
    if (len(questions), sum(q["abstain"] for q in questions), len(comparison), len(history)) != (15, 4, 90, 12):
        raise ValueError("Unexpected schedule size or label distribution")
    return {"khmer": data, "matched": comparison, "history": history}


def fingerprints():
    return {k: hashlib.sha256(json.dumps(v, sort_keys=True, ensure_ascii=False,
            separators=(",", ":")).encode()).hexdigest() for k, v in schedules().items()}


if __name__ == "__main__":
    if fingerprints() != json.loads((HERE / "digests.json").read_text()):
        raise SystemExit("Schedule drift. Stop before submission.")
    print("Verified 15 Khmer prompts, 90 matched observations, 12 history turns. Sent 0.")
