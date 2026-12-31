"""One M3.31 diagnostic in a new disposable cluster. Default is dependency checks only."""
import argparse
from contextlib import ExitStack
import fcntl
import os
from pathlib import Path
import sys
import tempfile

import preflight as d
from preflight import live, require
from m330 import run as prior
import timing


class Cluster(prior.DiagnosticCluster):
    def install_guard(self):
        d.prepare()
        self.db(d.GUARD.read_text())


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--live", action="store_true")
    args = parser.parse_args()
    if args.live:
        parser.error("M3.31 authorization consumed on 31 December 2026. No replay.")
    os.chdir(d.ROOT)
    os.umask(0o077)
    with d.PROMPTS.open("rb") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        _, audit = d.prepare()
        require(audit["attempts"] == 112 and audit["exposure"] == d.D("0.060687000"),
                "unexpected shared ledger")
        cfg = prior.settings()
        require(live.command("docker","context","show") == "desktop-linux", "unexpected context")
        live.preflight()
        live.check_images(cfg)
        print("Preflight passed. Prior exposure", audit["exposure"], "limit", d.CEILING, flush=True)
        if not args.live:
            return
        with tempfile.TemporaryDirectory(prefix="psar-d331-") as tmp, ExitStack() as stack:
            timing.build(Path(tmp), "D331")
            ctx = Cluster(stack, Path(tmp), cfg)
            ctx.out = d.OUT
            ctx.start()
            result = prior.collect(ctx, d)
        print("Completed. Estimated USD", result["estimated_usd"], "exposure", result["exposure"])


if __name__ == "__main__":
    try:
        main()
    except Exception as exc:
        detail = str(exc) if type(exc) is ValueError else live.diagnostic(exc)
        sys.exit("STOP: " + detail + (". Inspect checkpoints. Do not rerun." if d.OUT.exists() else ". No submissions."))
