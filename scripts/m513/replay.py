"""Offline only. Requires backend classes and a recent local Maven Surefire XML classpath."""
import csv
from pathlib import Path
import re
import subprocess
import tempfile
from xml.etree import ElementTree

here = Path(__file__).resolve().parent
root = here.parents[1]
backend = root / "backend"
report = backend / "target/surefire-reports/TEST-com.psar.ai.service.memory.PromptPrefixTest.xml"
cp = ElementTree.parse(report).find('./properties/property[@name="java.class.path"]').get("value")
with (root / "task/evidence/m5-deepseek/results.csv").open(encoding="utf-8") as f:
    rows = [r for r in csv.DictReader(f) if r["arm"] == "A"]
assert len(rows) == 30 and len({r["id"] for r in rows}) == 30
routing = "\n".join("\t".join([r["id"], "km" if r["lang"] == "Khmer" else "en",
                            r["prompt"], r["output"], r["usd"]]) for r in rows)
fixture = (backend / "src/test/java/com/psar/ai/service/memory/PromptPrefixTest.java").read_text()
turns = re.findall(r'\{"([^"]+)", "([^"]+)"\}', fixture)
history = "\n".join("\t".join(t) for t in turns)
with tempfile.TemporaryDirectory() as tmp:
    subprocess.run(["javac", "-proc:none", "-cp", cp, "-d", tmp, *sorted(here.glob("*.java"))], check=True)
    for name, data in [("chat.RouteProbe", routing), ("memory.PrefixProbe", history), ("rag.CacheProbe", routing)]:
        output = subprocess.run(["java", "-cp", tmp + ":" + cp, "com.psar.ai.service." + name],
                                input=data, text=True, stdout=subprocess.PIPE, check=True)
        for line in output.stdout.splitlines():
            if line.startswith(("A local", "B local", "C local", "Stable ", "Historical ", "Policy vector ")):
                print(line)
