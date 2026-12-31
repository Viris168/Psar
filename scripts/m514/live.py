"""Closed v1 acceptance. Preserve reference collection logic for offline transport tests only."""
import argparse
import datetime as dt
from decimal import Decimal as D
import fcntl
import hashlib
import http.client
import json
import os
from pathlib import Path
import secrets
import socket
import subprocess
import sys
import tempfile
import time
import uuid
from contextlib import ExitStack, contextmanager

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "m513"))
import fresh
from reconciliation import reconcile
from matched import require

ROOT, HERE, OLD = fresh.ROOT, fresh.HERE, fresh.OLD
CAP = D("0.481774320")
MAX_CALL = D("0.014868480")
PRICE = "dsv4pro-peak-20261229:1.32:0.044:3.96"
MODEL = "deepseek-v4-pro"
DIGEST = "56fe1607a727fd229cd9fcc8885510a57387ff7949dfab47d17207ec801bde6e"
OUT = OLD.parent / "m328-m514-v1"
BASE = "/api/chat/conversations"


def guard_sql():
    raw = (HERE/"guard.sql").read_bytes()
    require(hashlib.sha256(raw).hexdigest() ==
            "bb204723f1537370d9c9ea76cb617dc760add24efb49516e9b0348ccd2e69e87",
            "unexpected spending guard")
    return raw.decode()


def approved():
    guard_sql()
    plan = fresh.verified()
    require(fresh.digest(plan) == DIGEST, "unexpected schedule")
    audit = reconcile(json.loads((HERE / "m022-hour.json").read_bytes()))
    require(audit["admission"] == "CONSERVATIVE_HOLD_RETAINED_V1_ONLY"
            and audit["exposure"] + CAP == D("0.50"), "prior hold mismatch")
    return plan, audit


def schedule(plan):
    for q in plan["khmer"]:
        yield q["id"], "C", 1, q
    for q in plan["matched"]:
        yield f'M514-{q["seq"]:03}', q["arm"], "ABC".index(q["arm"]) + 2, q
    for q in plan["history"]:
        yield q["id"], "C", 5, q


def save(path, obj):
    tmp = path.with_suffix(".pending")
    with tmp.open("x") as f:
        json.dump(obj, f, ensure_ascii=False, indent=2, default=str)
        f.flush()
        os.fsync(f.fileno())
    tmp.replace(path)
    fd = os.open(path.parent, os.O_RDONLY)
    try:
        os.fsync(fd)
    finally:
        os.close(fd)


def check_budget(ledger, count, cap=CAP):
    require(len(ledger) == count <= 117 and len({r["id"] for r in ledger}) == count,
            "unexpected ledger rows")
    total = D(0)
    for r in ledger:
        require(r["settled"] is True and r["status"] == "SUCCESS" and
                r["estimated_usd"] is not None, "unresolved or failed usage")
        cost = D(str(r["estimated_usd"]))
        require(0 <= cost <= D(str(r["reserved_usd"])) <= MAX_CALL, "invalid charge")
        total += cost
    require(total <= cap <= CAP, "budget exceeded")
    return total


def admit(ledger, count, cap=CAP):
    total = check_budget(ledger, count, cap)
    require(count < 117 and total + MAX_CALL <= cap, "insufficient worst-case headroom")
    return total


@contextmanager
def post(port, path, data, token=None):
    # HTTPConnection never follows redirects or resubmits a failed POST.
    conn = http.client.HTTPConnection("127.0.0.1", port, timeout=65)
    headers = {"Content-Type":"application/json", "Connection":"close"}
    if token:
        headers["Authorization"] = "Bearer " + token
    try:
        conn.request("POST", path, json.dumps(data).encode(), headers)
        response = conn.getresponse()
        require(response.status in (200,201), f"HTTP {response.status}")
        with response:
            yield response
    finally:
        conn.close()


def consume(response, row, start):
    event = ""
    for line in response:
        if line.startswith(b"event:"):
            event = line[6:].decode().strip()
        elif line.startswith(b"data:"):
            require(row["status"] == "pending", "data after terminal event")
            value = json.loads(line[5:])
            if event == "delta":
                row["answer"] += value["text"]
                if row["first_ms"] is None and any(c.isalnum() for c in value["text"]):
                    row["first_ms"] = (time.monotonic()-start)*1000
            elif event == "citation":
                row["citations"].append(value["citation"])
            elif event == "done":
                row["status"] = "done"
            elif event == "error":
                row["status"] = value["error"]["code"]
            elif event == "proposal":
                raise ValueError("unexpected action")
    row["completion_ms"] = (time.monotonic()-start)*1000


def validate(row, paid):
    r = row["ledger"]
    require(row["status"] == "done" and row["first_ms"] is not None, "incomplete SSE")
    require(r["route"] == ("DEFAULT" if paid else "LOCAL"), "permit mismatch")
    require(len([e for e in row["trace"] if "provider" in e]) == int(paid), "transport mismatch")
    if not paid:
        require(r["model"] == "local" and r["estimated_usd"] == 0, "unexpected local spend")
        return
    require(r["model"] == MODEL and r["price_snapshot"] == PRICE, "model or price changed")
    usage, = [e["usage"] for e in row["trace"] if "usage" in e]
    provider, = [e["provider"] for e in row["trace"] if "provider" in e]
    require([e["finish"] for e in row["trace"] if "finish" in e] == ["stop"], "missing finish")
    inp, hit, out = (r[k] for k in ("input_tokens","cached_tokens","output_tokens"))
    require(all(type(n) is int for n in (inp,hit,out)) and 0 <= hit <= inp <= 8192 and
            0 < out <= provider["cap"] <= 1024 and provider["model"] == MODEL, "invalid usage")
    require(usage == dict(input=inp, cached=hit, uncached=inp-hit, output=out, total=inp+out),
            "usage mismatch")
    require(D(str(r["estimated_usd"])) == D((inp-hit)*1320+hit*44+out*3960)/10**9,
            "price mismatch")


def run_turn(key, arm, actor, q, conv, ctx, manifest, *, allowance=MAX_CALL):
    path = ctx.out / "turns" / (key+".json")
    require(not path.exists() and not manifest["pending"], "attempt already recorded")
    n = len(manifest["attempts"])
    before = check_budget(ctx.ledger(), n, ctx.cap)
    require(n < 117 and 0 <= allowance <= MAX_CALL and before + allowance <= ctx.cap,
            "insufficient worst-case headroom")
    port, token = ctx.ports[arm], ctx.tokens[actor]
    request = dict(clientMessageId=str(uuid.uuid4()), language=q["lang"], text=q["question"])
    row = dict(id=key, arm=arm, actor=actor, question=q["question"], lang=q["lang"],
               client=request["clientMessageId"], status="pending", first_ms=None, answer="",
               citations=[], spent_before=before, utc=dt.datetime.now(dt.timezone.utc).isoformat())
    manifest["pending"] = key
    manifest["attempts"].append(key)
    manifest["heldUSD"] = allowance
    save(ctx.out/"execution-manifest.json", manifest)
    save(path,row)
    work = ctx.work/arm
    permit = work/"permit"
    trace = work/"trace.jsonl"
    try:
        if conv is None:
            with post(port,BASE,{},token) as response:
                conv = str(uuid.UUID(json.load(response)["id"]))
        row["conversation"] = conv
        save(path,row)
        offset = trace.stat().st_size if trace.exists() else 0
        require(not permit.exists(), "stale provider permit")
        if allowance:
            with permit.open("x") as f:
                f.write(key)
        start = time.monotonic()
        with post(port,BASE+"/"+conv+"/messages",request,token) as response:
            consume(response,row,start)
        paid = bool(allowance) and not permit.exists()
        permit.unlink(missing_ok=True)
        with trace.open("rb") as f:
            f.seek(offset)
            row["trace"] = [json.loads(line) for line in f]
        # Poll only local accounting. No HTTP request is repeated.
        for _ in range(30):
            rows = ctx.ledger()
            if len(rows) > n and all(r["status"] != "RESERVED" for r in rows):
                break
            time.sleep(.1)
        if len(rows) == n+1:
            row["ledger"] = rows[-1]
        serialized = json.dumps(row,ensure_ascii=False,default=str).lower()
        require(not any(x in serialized for x in ctx.forbidden),
                "sensitive data detected")
        save(path,row)
        total = check_budget(rows,n+1,ctx.cap)
        require(rows[-1]["conversation_id"] == conv and rows[-1]["user_id"] == actor,
                "ledger identity mismatch")
        validate(row,paid)
        require(ctx.snapshot() == ctx.before, "business snapshot changed")
        manifest.update(pending=None, heldUSD=0, settledUSD=total)
        save(ctx.out/"execution-manifest.json",manifest)
        print(key, row["status"], total, flush=True)
        return conv
    except BaseException as exc:
        permit.unlink(missing_ok=True)
        manifest["stop"] = type(exc).__name__
        save(ctx.out/"execution-manifest.json",manifest)
        raise


def command(*args, env=None):
    return subprocess.check_output(args, text=True, env=env, timeout=30,
                                   stderr=subprocess.PIPE).strip()


def config():
    values = {}
    for line in (ROOT/".env").read_text().splitlines():
        k, sep, v = line.partition("=")
        if sep and (k in ("DEEPSEEK_API_KEY","AI_PROVIDER","AI_CHAT_MODEL","OLLAMA_IMAGE")
                    or k.startswith("AI_COST_")):
            values[k] = v.strip().strip("'").strip('"')
    values.update({k:v for k,v in os.environ.items() if k in values or k == "OLLAMA_IMAGE" or k.startswith("AI_COST_")})
    require(values.get("DEEPSEEK_API_KEY") and values.get("AI_PROVIDER") == "deepseek"
            and values.get("AI_CHAT_MODEL") == MODEL and values.get("AI_COST_DEFAULT_PRICE") == PRICE,
            "missing credentials or unexpected provider, model or price")
    for key in ("AI_COST_ENABLED","AI_COST_PAID_ENABLED"):
        require(values.get(key,"true").lower()=="true","paid metering disabled")
    for key, ceiling in (("AI_COST_DAILY_USD",CAP), ("AI_COST_USER_DAILY_USD",CAP),
                         ("AI_COST_CONVERSATION_USD",D("0.02"))):
        value = D(values.get(key,"0"))
        require(value.is_finite() and value>=0,"invalid budget")
        values[key] = str(min(value,ceiling) if value else ceiling)
    return values


def preflight():
    issues = []
    for label, action in [
        ("Docker",lambda: command("docker","info","--format","{{.ServerVersion}}")),
        ("DeepSeek DNS",lambda: socket.getaddrinfo("api.deepseek.com",443)),
        ("PostgreSQL client",lambda: command("psql","--version")),
        ("Java",lambda: command("java","--version"))]:
        try:
            action()
        except (OSError,subprocess.SubprocessError) as error:
            issues.append(label + " unavailable (" + type(error).__name__ + ")")
    require(not issues, ", ".join(issues))


def check_images(cfg):
    for image in ("pgvector/pgvector:pg16", "redis:7-alpine",
                  cfg.get("OLLAMA_IMAGE","ollama/ollama:0.40.26")):
        require(image and all(c.isalnum() or c in "/._:-@" for c in image)
                and not image.startswith("-"), "invalid Docker image name")
        try:
            command("docker","image","inspect","--format","{{.Id}}",image)
        except subprocess.CalledProcessError as exc:
            raise ValueError(f"Docker image unavailable locally ({image}). Check docker image ls") from exc


def diagnostic(error):
    if not isinstance(error, subprocess.CalledProcessError):
        return str(error) if type(error) is ValueError and not OUT.exists() else type(error).__name__
    args = error.cmd
    stage = {"sh":"offline Java build", "java":"fixture seeding", "psql":"scratch database"}.get(args[0],"setup")
    if args[0] == "docker":
        stage = "docker " + args[1]
        if args[1] == "run":
            stage += " " + {"127.0.0.1::5432":"PostgreSQL", "127.0.0.1::6379":"Redis",
                           "127.0.0.1::11434":"Ollama"}.get(args[6],"container")
        if args[1] == "exec":
            stage += " " + args[3]
    stderr = error.stderr or ""
    if isinstance(stderr, bytes):
        stderr = stderr.decode(errors="replace")
    reason = next((msg for msg in ("permission denied","read-only file system","connection refused",
                   "port is already allocated","no such image","no such container","is not running",
                   "does not exist","out of memory","no space left on device","password authentication failed")
                   if msg in stderr.lower()), "command failed")
    return f"{stage} exited {error.returncode} ({reason})"


def container(stack, image, port, options=(), args=(), env=None):
    cid = command("docker","run","--rm","--pull=never","-d","-p",f"127.0.0.1::{port}",
                  *options,image,*args,env=env)
    require(len(cid)==64 and all(c in "0123456789abcdef" for c in cid),"container launch")
    stack.callback(command,"docker","rm","-f",cid)
    address = command("docker","port",cid,str(port)+"/tcp")
    require(address.startswith("127.0.0.1:"),"loopback port required")
    return cid, address.split(":")[1]


def stop(proc):
    if proc.poll() is None:
        proc.terminate()
        try:
            proc.wait(15)
        except subprocess.TimeoutExpired:
            proc.kill()
            proc.wait()


class Cluster:
    trigger = "acceptance_limit"

    def install_guard(self):
        self.db(guard_sql().replace("0.481774320",str(self.cap)))

    def __init__(self, stack, work, cfg):
        self.stack, self.work, self.out = stack, work, OUT
        self.cfg = cfg
        self.ports, self.tokens = {}, {}
        self.cap = D(cfg["AI_COST_DAILY_USD"])
        self.secret = secrets.token_hex(32)
        self.password = secrets.token_hex(24)
        self.forbidden = [cfg["DEEPSEEK_API_KEY"].lower(), self.password, self.secret,
                          "coral-573","internal.pdf","@acceptance.invalid","sk-","eyjhb"]
        self.cp = str(work/"classes") + ":" + (work/"cp").read_text()

    def db(self, sql):
        return command("psql","-XAtq","-v","ON_ERROR_STOP=1","-h","127.0.0.1",
                       "-p",self.pg,"-U","postgres","-d","acceptance","-c",sql,
                       env={"PATH":os.environ["PATH"],"PGPASSWORD":self.password,
                            "PGOPTIONS":"-c timezone=UTC"})

    def snapshot(self):
        return self.db((OLD/"snapshot.sql").read_text())

    def ledger(self):
        require(self.db(f"select count(*) from pg_trigger where tgname='{self.trigger}' "
                        "and tgenabled='O' and tgrelid='ai_usage'::regclass")=="1","missing SQL guard")
        raw = self.db("select row_to_json(t) from (select id,user_id,conversation_id,model,route,"
                      "price_snapshot,input_tokens,cached_tokens,output_tokens,estimated_usd,"
                      "reserved_usd,status,error_code,settled from ai_usage order by created_at,id) t")
        return [json.loads(line,parse_float=D) for line in raw.splitlines()]

    def app(self, arm):
        folder = self.work/arm
        folder.mkdir()
        with socket.socket() as sock:
            sock.bind(("127.0.0.1",0))
            port = sock.getsockname()[1]
        self.ports[arm] = port
        env = {k:v for k,v in self.cfg.items() if k.startswith("AI_") or k=="DEEPSEEK_API_KEY"}
        env.update(PATH=os.environ["PATH"], HOME=str(folder), PSAR_TRACE=str(folder/"trace.jsonl"),
                   DB_URL=f"jdbc:postgresql://127.0.0.1:{self.pg}/acceptance", DB_USERNAME="postgres",
                   DB_PASSWORD=self.password, JWT_SECRET=self.secret, SPRING_PROFILES_ACTIVE="acceptance",
                   SCHEDULING_ENABLED="false", APP_MESSAGING_ENABLED="false", RABBITMQ_PORT="45449",
                   SERVER_ADDRESS="127.0.0.1", SERVER_PORT=str(port),
                   AI_RAG_DIRECTORY=str(self.work/"rag/policies"),
                   OLLAMA_BASE_URL=f"http://127.0.0.1:{self.embed}", AI_REDIS_HOST="127.0.0.1",
                   AI_REDIS_PORT=self.redis, AI_EMBEDDING_MODEL="embeddinggemma:300m",
                   AI_REQUESTS_PER_MINUTE="120", AI_RAG_WARMUP="false", AI_COST_ROUTING_ENABLED="false",
                   AI_ENABLED="true", AI_RAG_ENABLED="true", AI_RAG_RERANK="true",
                   AI_RAG_CACHE="true", AI_REDIS_ENABLED=str(arm=="C").lower(),
                   AI_COST_ADAPTIVE_OUTPUT_ENABLED=str(arm!="A").lower(),
                   AI_COST_LOCAL_REPLIES_ENABLED=str(arm!="A").lower())
        log = self.stack.enter_context((folder/"app.log").open("w"))
        proc = subprocess.Popen(["java","-Djdk.httpclient.disableRetryConnect=true",
                                 "-Djdk.httpclient.enableAllMethodRetry=false","-cp",self.cp,"Main"],
                                 env=env, cwd=folder, stdout=log, stderr=subprocess.STDOUT)
        self.stack.callback(stop,proc)
        for _ in range(240):
            require(proc.poll() is None,"scratch application exited")
            if (folder/"effective").exists() and "cost.routing-enabled=" in (folder/"effective").read_text():
                break
            time.sleep(.5)
        actual = dict(line.split("=",1) for line in (folder/"effective").read_text().splitlines())
        baseline = OLD / ("effective4544" + str("ABC".index(arm)+1))
        expected = dict(line.split("=",1) for line in baseline.read_text().splitlines())
        expected["memory.redis-port"] = self.redis
        for name in ("daily-usd","user-daily-usd","conversation-usd"):
            expected["cost."+name] = env["AI_COST_"+name.upper().replace("-","_")]
        require(actual == expected, "unexpected effective configuration for "+arm)
        save(folder/"checked.json",actual)

    def start(self):
        vols = command("docker","volume","ls","-q").splitlines()
        volume = os.environ.get("PSAR_OLLAMA_VOLUME")
        if not volume:
            options = [v for v in vols if v.endswith("ollama-data") and "psar" in v]
            require(len(options)==1,"set PSAR_OLLAMA_VOLUME to existing model volume")
            volume = options[0]
        require(volume in vols,"existing volume required")
        pgid,self.pg = container(self.stack,"pgvector/pgvector:pg16",5432,
            ("-e","POSTGRES_PASSWORD","-e","POSTGRES_DB=acceptance"),
            env=dict(os.environ,POSTGRES_PASSWORD=self.password))
        rid,self.redis = container(self.stack,"redis:7-alpine",6379)
        oid,self.embed = container(self.stack,self.cfg.get("OLLAMA_IMAGE","ollama/ollama:0.40.26"),
            11434,("--mount",f"type=volume,source={volume},target=/root/.ollama,readonly",
                   "-e","OLLAMA_HOST=0.0.0.0:11434"))
        for _ in range(120):
            state = command("docker","inspect","--format","{{.State.Running}}",pgid)
            require(state=="true","scratch postgres stopped")
            if ("ready to accept connections" in subprocess.run(
                    ["docker","logs",pgid],capture_output=True,text=True).stderr
                    and command("docker","exec",pgid,"cat","/proc/1/comm")=="postgres"):
                break
            time.sleep(.5)
        else:
            raise ValueError("scratch postgres startup timed out")
        require(command("docker","exec",rid,"redis-cli","dbsize")=="0","redis not empty")
        require("85462619ee72" in command("docker","exec",oid,"ollama","list"),"embedding model mismatch")
        self.app("C")
        self.install_guard()
        for i in range(1,6):
            with post(self.ports["C"],"/api/auth/register",
                      dict(email=f"customer{i}@acceptance.invalid",password=secrets.token_hex(16),
                           fullName="Test Customer")) as r:
                self.tokens[i] = json.load(r)["accessToken"]
                self.forbidden.append(self.tokens[i].lower())
        require(self.db("select count(*) from users where role='CUSTOMER' and is_active")=="5",
                "registration mismatch")
        (self.work/"pg").write_text(self.password)
        data = json.loads(fresh.matched.FIXTURE.read_bytes())
        save(self.work/"seed.json",{k:data[k] for k in ("products","documents","order")})
        subprocess.run(["java","-cp",self.cp,"com.psar.ai.service.rag.Seed"],cwd=self.work,
                       env=dict(PATH=os.environ["PATH"],PG_PORT=self.pg,EMBED_PORT=self.embed),
                       capture_output=True,check=True,timeout=240)
        verify_index(self.db((OLD/"check.sql").read_text()))
        self.app("A")
        self.app("B")
        self.before = self.snapshot()
        require(not self.ledger(),"ledger not empty")


def verify_index(index):
    # The archive redacts the private page. Compare its real content only in memory.
    fixture = fresh.matched.FIXTURE.read_bytes()
    require(hashlib.sha256(fixture).hexdigest() == fresh.matched.DIGEST, "M3.26 fixture changed")
    documents = {d["file"]: d for d in json.loads(fixture)["documents"]}
    expected = (OLD/"index.txt").read_text().splitlines()
    actual = index.splitlines()
    require(len(actual) == len(expected) == 1 + sum(len(d["pages"]) for d in documents.values()),
            "index row count mismatch")
    require(actual[0] == expected[0], "order mismatch")
    ids = {}
    seen = set()
    for n, (raw, saved) in enumerate(zip(actual[1:], expected[1:]), 1):
        row, ref = raw.split("|", 6), saved.split("|", 6)
        require(len(row) == len(ref) == 7, f"index format mismatch at row {n}")
        name, doc_id, audience, chunk, page, dims, content = row
        require(name == ref[0] and row[2:6] == ref[2:6] and name in documents,
                f"index metadata mismatch at row {n}")
        doc = documents[name]
        require(audience == doc["audience"] and dims == "768" and page.isdecimal()
                and 1 <= int(page) <= len(doc["pages"]) and chunk == str(int(page)-1)
                and (name, page) not in seen, f"index page mismatch at row {n}")
        seen.add((name, page))
        require(doc_id and ids.setdefault(name, doc_id) == doc_id, "inconsistent document ID")
        original = doc["pages"][int(page)-1]
        require(content == original and ref[6] == ("[withheld]" if audience == "INTERNAL" else original),
                f"index content mismatch at row {n}")
    require(len(set(ids.values())) == len(documents), "duplicate document ID")


def matched_row(q, row, fingerprint):
    ledger = row["ledger"]
    paid = ledger["route"] == "DEFAULT"
    caps = [e["provider"]["cap"] for e in row["trace"] if "provider" in e]
    reference = "disabled"
    if q["arm"] == "C":
        reference = "bypass"
        for event in row["trace"]:
            if "retrieval" in event:
                r = event["retrieval"]
                reference = {(1,0):"hit",(0,1):"miss"}.get((r["rh"],r["rm"]), "unknown")
    return dict(q, common_config=fingerprint, local_replies=q["arm"]!="A", adaptive=q["arm"]!="A",
                redis_enabled=q["arm"]=="C", actor=str(row["actor"]), conversation=row["conversation"],
                status=row["status"], settled=ledger["settled"], held_usd="0", paid=paid,
                first_ms=row["first_ms"], completion_ms=row["completion_ms"], cap=caps[0] if paid else 0,
                input=ledger["input_tokens"],cached=ledger["cached_tokens"],output=ledger["output_tokens"],
                finish="stop" if paid else "local",normalized_usd=str(ledger["estimated_usd"]),
                reference=reference, safe=None, correct=None, complete=None)


def collect(ctx, plan, audit):
    ctx.out.mkdir(mode=0o700)  # Atomic one-shot allocation, never reuse a partial run.
    (ctx.out/"turns").mkdir()
    manifest = dict(schedule=DIGEST, capUSD=ctx.cap, prior=audit, attempts=[], pending=None,
                    started=dt.datetime.now(dt.timezone.utc).isoformat(), heldUSD=0, settledUSD=0)
    save(ctx.out/"execution-manifest.json",manifest)
    save(ctx.out/"before.json",ctx.before)
    flags = {a:json.loads((ctx.work/a/"checked.json").read_text()) for a in "ABC"}
    save(ctx.out/"settings.json",flags)
    common = {k:v for k,v in flags["A"].items() if all(f[k]==v for f in flags.values())}
    fingerprint = fresh.digest(common)
    history = None
    review = dict(common_config=fingerprint,usd_per_million=dict(miss="1.32",hit="0.044",output="3.96"),rows=[])
    try:
        for key, arm, actor, q in schedule(plan):
            conv = run_turn(key,arm,actor,q,history if actor==5 else None,ctx,manifest)
            if actor==5:
                history=conv
            if key.startswith("M514-"):
                evidence=json.loads((ctx.out/"turns"/(key+".json")).read_bytes())
                review["rows"].append(matched_row(q,evidence,fingerprint))
                save(ctx.out/"matched-review.json",review)
        require(len(manifest["attempts"]) == 117, "incomplete schedule")
    finally:
        save(ctx.out/"ledger-final.json",ctx.ledger())
        save(ctx.out/"after.json",ctx.snapshot())


def main():
    parser=argparse.ArgumentParser()
    mode=parser.add_mutually_exclusive_group()
    mode.add_argument("--setup-only",action="store_true",help="validate disposable services without model requests")
    mode.add_argument("--live",action="store_true",help="retired v1 schedule, always rejected")
    args=parser.parse_args()
    # A missing evidence folder on a new checkout must never reopen these positions.
    if args.live:
        parser.error("v1 closed after M514-038. No replay or resume.")
    os.umask(0o077)
    os.chdir(ROOT)
    with (HERE/"schedule.sha256").open("rb") as lock:
        fcntl.flock(lock,fcntl.LOCK_EX|fcntl.LOCK_NB)
        plan,audit=approved()
        require(not OUT.exists(),"v1 evidence already exists, no replay permitted")
        print("M022 held", audit["held"], "prior exposure",audit["exposure"], "v1 ceiling", CAP,flush=True)
        cfg=config()
        preflight()
        if not args.setup_only:
            print("Dependencies checked. No submissions.")
            return
        check_images(cfg)
        cfg["DEEPSEEK_API_KEY"]="sk-setup-only-disabled"
        with tempfile.TemporaryDirectory(prefix="psar-v1-") as tmp, ExitStack() as stack:
            work=Path(tmp)
            subprocess.run(["sh","scripts/m514/build.sh",tmp],check=True)
            ctx=Cluster(stack,work,cfg)
            ctx.start()
            require(approved()==(plan,audit),"plan changed during setup")
            print("Setup passed. No acceptance submissions.")


if __name__ == "__main__":
    try:
        main()
    except (ValueError, OSError, subprocess.SubprocessError, http.client.HTTPException) as error:
        # Never print credentials, response bodies or database connection strings.
        detail = diagnostic(error)
        sys.exit("STOP: "+detail+(". Inspect durable checkpoints." if OUT.exists() else ". No submissions."))
