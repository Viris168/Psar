"""Build the separate M5.13 history schedule. No transport or application calls."""
import csv
import hashlib
import json
from pathlib import Path

import matched

HERE = Path(__file__).resolve().parents[2] / "task/acceptance/m513"


def read_csv(name):
    with (HERE / name).open(encoding="utf-8", newline="") as f:
        return list(csv.DictReader(f))


def schedule():
    data = matched.FIXTURE.read_bytes()
    if hashlib.sha256(data).hexdigest() != matched.DIGEST:
        raise ValueError("M3.26 fixture changed")
    source = {q["id"]: q for q in json.loads(data)["questions"]}
    turns = []
    # One retained C conversation. Require eight eligible chat prompts before policy repeats.
    history = read_csv("history.csv")
    for i, q in enumerate(history + [source[k] for k in ("EN04", "KM04", "EN04", "KM04")]):
        turns.append(dict(q, id=f"MT{i+1:02d}", conversation="C-history", arm="C"))
    return turns


def digest(turns):
    return hashlib.sha256(json.dumps(turns, sort_keys=True).encode()).hexdigest()


if __name__ == "__main__":
    turns = schedule()
    if digest(turns) != (HERE / "history.sha256").read_text().strip():
        raise SystemExit("Schedule changed. Review the offline fixtures before proceeding.")
    print(json.dumps(turns, ensure_ascii=False, indent=2))
