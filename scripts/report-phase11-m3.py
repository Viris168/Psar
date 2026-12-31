"""Summarize complete, synthetic PolicyBenchmarkIT captures. Never read environment credentials."""
import argparse
from phase11_usage import estimate
import csv
import json
import math
from pathlib import Path
from statistics import mean

root = Path(__file__).resolve().parents[1]
target = root / "backend/target"
comparison, latency, costs = [], [], []
args = argparse.ArgumentParser()
args.add_argument("--fresh-error")
args.add_argument("--original-error")
args.add_argument("--sse",type=Path)
args.add_argument("--out",type=Path,default=root/"task/evidence")
options = args.parse_args()
out = options.out
out.mkdir(parents=True,exist_ok=True)


def save(name, rows):
    with (out / ("m3-" + name + ".csv")).open("x", encoding="utf8", newline="") as stream:
        writer = csv.DictWriter(stream, fieldnames=rows[0], lineterminator="\n")
        writer.writeheader()
        writer.writerows(rows)


def percentiles(dataset, stage, values):
    sample = sorted(values)
    if sample:
        latency.append(dict(dataset=dataset, stage=stage, n=len(sample),
                            **{f"p{p}_ms": sample[math.ceil(len(sample)*p/100)-1] for p in (50,95,99)}))


def page(ref):
    return f"{ref['title']}#{ref['page']}"


def summarize(dataset, prefix):
    def capture(kind):
        return [json.loads(line) for line in (target / f"{prefix}-{kind}.jsonl").read_text().splitlines()]
    cases, answers = capture("retrieval"), capture("results")
    failure = getattr(options, dataset + "_error")
    if answers and "failure" in answers[-1]:
        failure = answers.pop()["failure"]
    assert 0 < len(answers) <= 150 and (len(answers) == 150 or failure)
    assert len({item["case"]["question"] for item in cases}) == len(cases) == 150
    rows = []
    for number, item in enumerate(cases, 1):
        q, metrics = item["case"], item["metrics"]
        live = answers[number-1] if number <= len(answers) else None
        if live:
            assert {**q, "pages":sorted(q["pages"])} == {**live["case"],"pages":sorted(live["case"]["pages"])}
        result = live["result"] if live else {"text":"", "citations":[]}
        usage = live["metrics"] if live else {}
        status = "completed" if live else failure if number == len(answers)+1 else "unattempted"
        expected = {f"{q['file']}#{n}" for n in q["pages"]}
        refs = result["citations"]
        sources = [page(r) for r in refs]
        text = result["text"]
        for ref in refs:
            assert ref in live["retrieved"]
            assert any(h["passage"]["source"] == ref and h["passage"]["text"] in text
                       for h in live["candidates"])
        branches = [[h["passage"]["source"] for h in item["candidates"] if h["lexical"] == flag]
                    for flag in (True, False)]
        rankings = branches + [item[key] for key in ("rrf","reranked","retrieved")]
        names = ("keyword","vector","rrf","reranked","pipeline")
        scores = {name: len(expected.intersection(map(page, ranking[:5])))/len(expected) if expected else ""
                  for name, ranking in zip(names, rankings)}
        abstained = not refs and text in ("I could not verify this policy.", "ខ្ញុំមិនអាចផ្ទៀងផ្ទាត់គោលការណ៍នេះបានទេ។")
        covered = expected.issubset(sources) and all(r["title"] == q["file"] for r in refs)
        # Extractive rubric. The required pages contain the full rule, including its exceptions.
        rows.append(dict(case=number, language=q["language"], question=q["question"],
                         expected=" ".join(sorted(expected)), **scores,
                         selected=" ".join(map(page,item["retrieved"])), answer_status=status,
                         answer_path=live.get("path","legacy") if live else "",
                         answer_context=" ".join(map(page,live["retrieved"])) if live else "", cited=" ".join(sources),
                         versions=" ".join(r["documentId"] for r in refs), answer=text.replace("\n"," "),
                         required_coverage=int(covered) if expected and live else "",
                         exact_evidence=int(set(sources)==expected) if expected and live else "",
                         abstained=int(abstained) if live else "", calls=usage.get("calls",0) if live else "",
                         input_tokens=usage.get("input"),output_tokens=usage.get("output"),
                         total_tokens=usage.get("total"), **{k:metrics.get(k) for k in
                         ("embeddingUs","keywordMs","vectorMs","rrfUs","rerankUs")},
                         retrievalMs=item["retrievalMs"], model=usage.get("providerModel"), cached=usage.get("cached"),
                         providerUs=usage.get("providerUs",usage.get("geminiUs")), ms=live["ms"] if live else None))
    for lang in ("en","km","mixed"):
        group = [r for r in rows if r["language"] == lang]
        supported = [r for r in group if r["expected"]]
        missing = [r for r in group if not r["expected"]]
        assert (len(supported),len(missing)) == ((10,0) if lang=="mixed" else (50,20))
        scored = [r for r in supported if r["answer_status"]=="completed"]
        negatives = [r for r in missing if r["answer_status"]=="completed"]
        comparison.append(dict(dataset=dataset, language=lang, answerable=len(supported),
                               **{key:mean(r[key] for r in supported) for key in names},
                               scored=len(scored),covered=sum(r["required_coverage"] for r in scored),
                               exact=sum(r["exact_evidence"] for r in scored),
                               unsupported_scored=len(negatives), abstained=sum(r["abstained"] for r in negatives)))
    for key in ("embeddingUs","keywordMs","vectorMs","rrfUs","rerankUs","retrievalMs","providerUs","ms"):
        percentiles(dataset, "answer" if key=="ms" else key[:-2],
                    [r[key]/(1000 if key.endswith("Us") else 1) for r in rows if r[key] is not None])
    calls = [r for r in rows if r["calls"]]
    assert all(r["input_tokens"] and r["total_tokens"] for r in calls)
    prompt = sum(r["input_tokens"] for r in calls)
    output = sum(r["output_tokens"] for r in calls)
    total = sum(r["total_tokens"] for r in calls)
    # Legacy captures were Gemini. Unknown cache usage is charged at the miss rate.
    usd = sum(estimate(r["model"], r["input_tokens"], r["cached"], r["total_tokens"]-r["input_tokens"])
              for r in calls)/len(answers)
    costs.append(dict(dataset=dataset, completed_questions=len(answers), stream_calls=len(calls), input_tokens=prompt,
                      output_tokens=output,total_tokens=total,cached_tokens=sum(r["cached"] for r in calls) if all(r["cached"] is not None for r in calls) else "unavailable",
                      usd_per_question=round(usd,10),usd_per_1000=round(usd*1000,7),
                      usd_per_10000=round(usd*10000,6)))
    return rows


fresh = summarize("fresh","fresh")
original = summarize("original","policy")
save("fresh-live-results",fresh)
save("original-live-results",original)
save("retrieval-comparison",comparison)
if options.sse:
    with options.sse.open() as stream:
        grounded = [r for r in csv.DictReader(stream) if r["status"]=="grounded"]
    for stage in ("first_text","completion"):
        percentiles("sse",stage,[float(r[stage+"_ms"]) for r in grounded])
save("latency-report",latency)
save("cost-report",costs)
