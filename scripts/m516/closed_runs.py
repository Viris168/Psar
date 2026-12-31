"""Read-only integrity and shared-budget check for the two closed acceptance runs."""
from decimal import Decimal
from hashlib import sha256
import json
from pathlib import Path


ROOT = Path(__file__).resolve().parents[2] / "task/evidence/phase11-live-acceptance"
ARCHIVES = {
    "20261230T100620Z": "192dda94952a695370a5ac62f485096f86bd838fb009677fddd62b8d055694e3",
    "m328-m514-v1": "1f4a9fc978ae9ec833da4ef625015763e9f40da52e728ec0f29dc5c2e5553479",
}
POSITIONS = {
    "20261230T100620Z": [f"KM{i:02}" for i in range(1, 16)] + [f"M{i:03}" for i in range(1, 23)],
    "m328-m514-v1": [f"K328-{i:02}" for i in range(1, 16)] + [f"M514-{i:03}" for i in range(1, 39)],
}
HOLDS = {"M022": Decimal("0.011605440"), "M514-038": Decimal("0.014868480")}


def require(condition, message):
    if not condition:
        raise ValueError(message)


def fingerprint(directory):
    digest = sha256()
    for path in sorted(directory.rglob("*")):
        require(not path.is_symlink(), "unexpected archive link")
        if path.is_file():
            entry = f"{path.relative_to(directory).as_posix()} {sha256(path.read_bytes()).hexdigest()}\n"
            digest.update(entry.encode())
    return digest.hexdigest()


def load(data):
    return json.loads(data, parse_float=Decimal)


def verify(root=ROOT):
    ids, conversations, clients = set(), set(), set()
    settled, reservations = Decimal(0), {}
    for name, expected in ARCHIVES.items():
        directory = root / name
        require(fingerprint(directory) == expected, f"archive changed or missing: {name}")
        positions = load((directory / "execution-manifest.json").read_bytes())["attempts"]
        require(positions == POSITIONS[name], "closed schedule changed")
        if name == "m328-m514-v1":
            rows = load((directory / "ledger-final.json").read_bytes())
        else:
            rows = [load(line) for line in (directory / "ledger-final.jsonl").read_bytes().splitlines()]
        for key, row in zip(positions, rows, strict=True):
            turn = load((directory / "turns" / (key + ".json")).read_bytes())
            require(turn["id"] == key and turn["conversation"] == row["conversation_id"]
                    and all(row[k] == v for k, v in turn["ledger"].items()), "checkpoint mismatch")
            ids.add(row["id"])
            conversations.add(turn["conversation"])
            clients.add(turn["client"])
            if key in HOLDS:
                require(row["settled"] is False and row["status"] == "FAILED"
                        and row["estimated_usd"] is None, "unresolved attempt changed")
                reservations[key] = Decimal(row["reserved_usd"])
            else:
                require(row["settled"] is True and row["status"] == "SUCCESS", "unexpected failure")
                cost = Decimal(row["estimated_usd"])
                require(0 <= cost <= Decimal(row["reserved_usd"]), "invalid settlement")
                settled += cost
    require(len(ids) == len(clients) == len(conversations) == 90, "duplicate or missing attempt")
    require(reservations == HOLDS and settled == Decimal("0.023288672"), "accounting mismatch")
    held = sum(reservations.values())
    exposure = settled + held
    return dict(attempts=len(ids), settled_estimates=settled, reservations=reservations, held=held,
                exposure=exposure, headroom=Decimal("0.50") - exposure, admission="BLOCKED")


if __name__ == "__main__":
    print(json.dumps(verify(), default=str, indent=2))
