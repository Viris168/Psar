"""Compare completed archived replies with the local estimator. No provider calls."""
import csv
import json
import statistics
import subprocess
import tempfile
from pathlib import Path
from xml.etree import ElementTree

ROOT = Path(__file__).resolve().parents[2]
EVIDENCE = ROOT / "task/evidence"
LIVE = EVIDENCE / "phase11-live-acceptance"
LATEST = LIVE / "20261230T100620Z"


def main():
    report = ROOT / "backend/target/surefire-reports/TEST-com.psar.ai.ChatControllerTest.xml"
    cp = ElementTree.parse(report).find('./properties/property[@name="java.class.path"]').get("value")
    with (EVIDENCE / "m5-deepseek/results.csv").open(encoding="utf-8") as source:
        rows = [r for r in csv.DictReader(source) if r["arm"] == "A" and r["finish"] == "stop"]
    if len(rows) != 30 or len({r["id"] for r in rows}) != 30:
        raise ValueError("Expected 30 completed baseline replies")

    with tempfile.TemporaryDirectory() as tmp:
        files = []
        for index, row in enumerate(rows):
            file = Path(tmp) / f"{index}.json"
            file.write_text(json.dumps({"id": row["id"], "answer": row["answer"]}))
            files.append(file)
        files.extend([LIVE / "20261230T051937Z/turns/C-MT03.json", LATEST / "turns/M022.json"])
        output = subprocess.check_output(["java", "-cp", cp, LATEST / "Count.java", *files], text=True)
    counts = {parts[0]: int(parts[1]) for parts in map(str.split, output.splitlines())
              if len(parts) == 2 and parts[1].isdigit()}
    for lang in ("English", "Khmer"):
        ratios = [counts[r["id"]] / int(r["output"]) for r in rows if r["lang"] == lang]
        print(f"{lang} local/provider ratio n={len(ratios)} median={statistics.median(ratios):.3f} "
              f"range={min(ratios):.3f}–{max(ratios):.3f}")
    for case in ("M022", "MT03"):
        print(f"{case} visible local tokens={counts[case]}, provider usage unknown")


if __name__ == "__main__":
    main()
