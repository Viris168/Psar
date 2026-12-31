"""One authorized six-position diagnostic. No paid traffic unless --live is explicit."""
import argparse
from contextlib import ExitStack
import datetime as dt
import fcntl
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile

import diagnostic as d
from diagnostic import D, live, require

OUT = d.closed_runs.ROOT / "m329-diagnostic"
LOCAL = (
    "សងប្រាក់ទៅកាតឥណពន្ធដើម ក្នុងរយៈពេល 9 ថ្ងៃធ្វើការ បន្ទាប់ពីការអនុម័ត [1]។",
    "ដើម្បីប្ដូរទំនិញ ត្រូវភ្ជាប់ឆ្នាំងសាក និងក្រណាត់មកជាមួយ។ ទំនិញដែលមានកញ្ចក់ឆ្កូតមិនអាចប្ដូរវិញបានទេ [1]។",
    "ដើម្បីទាមទារការធានា ត្រូវបង្ហាញវិក្កយបត្រឌីជីថលច្បាប់ដើម។ ច្បាប់ថតចម្លងតែមួយមុខមិនគ្រប់គ្រាន់ទេ [1]។",
)


class DiagnosticCluster(live.Cluster):
    trigger = "diagnostic_limit"

    def install_guard(self):
        d.prepare()
        self.db(d.GUARD.read_text())


def settings():
    cfg = live.config()
    cfg.setdefault("OLLAMA_IMAGE", "psar-m3-ollama-cpu:0.40.26")
    for name in ("AI_COST_DAILY_USD", "AI_COST_USER_DAILY_USD"):
        cfg[name] = str(min(D(cfg[name]), d.CEILING))
    require(D(cfg["AI_COST_DAILY_USD"]) == d.CEILING and
            min(D(cfg["AI_COST_USER_DAILY_USD"]), D(cfg["AI_COST_CONVERSATION_USD"])) >= live.MAX_CALL,
            "configured limit below frozen diagnostic requirement")
    for field, value in (("SIMPLE", "200"), ("COMPARISON", "500")):
        require(cfg.get("AI_COST_"+field+"_OUTPUT_TOKENS", value) == value, "output cap mismatch")
    return cfg


def local_answer(i, case):
    name, page = case["page"].split("#")
    docs = json.loads(live.fresh.matched.FIXTURE.read_bytes())["documents"]
    doc, = [item for item in docs if item["file"] == name and item["audience"] == "PUBLIC"]
    return LOCAL[i] + "\nសូមពិនិត្យលក្ខខណ្ឌក្នុងអត្ថបទគោលការណ៍ដើមខាងក្រោម៖\n\n[1] " + doc["pages"][int(page)-1]


def collect(ctx):
    cases, prior = d.prepare()
    require(ctx.cap == d.CEILING and prior["exposure"] + ctx.cap <= D("0.50"), "cap mismatch")
    require(not ctx.ledger() and ctx.snapshot() == ctx.before, "unexpected initial state")
    ctx.out.mkdir(mode=0o700)  # Exclusive allocation is permanent even if interrupted.
    (ctx.out / "turns").mkdir()
    manifest = dict(schedule=d.DIGEST, prior=prior, capUSD=ctx.cap, attempts=[], pending=None,
                    heldUSD=0, settledUSD=0, started=dt.datetime.now(dt.timezone.utc).isoformat(),
                    authorization="six positions only", localReview=False)
    path = ctx.out / "execution-manifest.json"
    live.save(path, manifest)
    live.save(ctx.out / "before.json", ctx.before)
    live.save(ctx.out / "settings.json", {a: json.loads((ctx.work/a/"checked.json").read_bytes()) for a in "ABC"})
    rows = []
    try:
        for i, (case, actor) in enumerate(zip(cases, d.ACTORS, strict=True)):
            require(d.prepare(assessing=True) == (cases, prior), "archive or packet changed")
            allowance = d.reserve(case["cap"])
            require(not allowance or manifest["localReview"], "local checks incomplete")
            key = case["id"]
            print("Starting", key, "maximum USD", allowance, flush=True)
            live.run_turn(key, case["arm"], actor, case, None, ctx, manifest, allowance=allowance)
            row = json.loads((ctx.out / "turns" / (key+".json")).read_bytes(), parse_float=D)
            rows.append(row)
            require(d.check_prefix(rows, cases) == manifest["settledUSD"], "ledger mismatch")
            if not allowance:
                require(row["answer"] == local_answer(i, case), "local answer differs from reviewed policy")
                require(row["first_ms"] <= 3000, "local first text above 3000 ms")
                if i == 2:
                    manifest["localReview"] = True
                    live.save(path, manifest)
                    print("Three local answers, citations and timings passed.", flush=True)
        result = d.assess(rows)
        require(ctx.snapshot() == ctx.before, "snapshot changed")
        live.save(ctx.out / "checkpoints.json", rows)
        live.save(ctx.out / "summary.json", result)
        return result
    except BaseException as error:
        manifest["stop"] = type(error).__name__
        live.save(path, manifest)
        raise
    finally:
        live.save(ctx.out / "ledger-final.json", ctx.ledger())
        live.save(ctx.out / "after.json", ctx.snapshot())


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--setup-only", action="store_true", help="scratch services and seed with dummy key")
    mode.add_argument("--live", action="store_true", help="single authorized run, no replay")
    args = parser.parse_args()
    os.umask(0o077)
    os.chdir(d.ROOT)
    with d.PROMPTS.open("rb") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        _, audit = d.prepare()
        print("Prior exposure USD", audit["exposure"], "diagnostic maximum USD", d.CEILING, flush=True)
        cfg = settings()
        live.preflight()
        live.check_images(cfg)
        if not (args.live or args.setup_only):
            print("Preflight passed. No submissions.")
            return
        if args.setup_only:
            cfg["DEEPSEEK_API_KEY"] = "sk-diagnostic-disabled"
        with tempfile.TemporaryDirectory(prefix="psar-d329-") as tmp, ExitStack() as stack:
            subprocess.run(["sh","scripts/m514/build.sh",tmp], check=True)
            ctx = DiagnosticCluster(stack, Path(tmp), cfg)
            ctx.out = OUT
            ctx.start()
            if args.setup_only:
                print("Setup passed. No submissions.")
                return
            result = collect(ctx)
        print(json.dumps(result, default=str, indent=2))


if __name__ == "__main__":
    try:
        main()
    except Exception as exc:
        # Do not expose raw database output, provider responses or subprocess arguments.
        detail = str(exc) if type(exc) is ValueError else live.diagnostic(exc)
        sys.exit("STOP: " + detail + (". Inspect checkpoints. Do not rerun." if OUT.exists() else ". No submissions."))
