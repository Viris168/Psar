"""Opt-in live model comparison. Uses only the synthetic routing fixture and project key."""
import argparse, json, re, time
from pathlib import Path
from datetime import datetime, timezone
import requests

root = Path(__file__).resolve().parents[1]
def run(output, resume):
    cfg = dict(line.split("=", 1) for line in (root / ".env").read_text().splitlines()
               if "=" in line and not line.startswith("#"))
    key = cfg.get("DEEPSEEK_API_KEY", "").strip().strip("\"'")
    if cfg.get("AI_PROVIDER") != "deepseek" or not key:
        raise SystemExit("Set AI_PROVIDER=deepseek and DEEPSEEK_API_KEY in .env before running.")
    default, fast = cfg["AI_CHAT_MODEL"], cfg["AI_COST_FAST_MODEL"]
    if (default, fast) != ("deepseek-v4-pro", "deepseek-flash"):
        raise ValueError("Check pricing and model IDs before changing the experiment.")
    fixture = (root / "backend/src/test/java/com/psar/ai/service/cost/CostLedgerIT.java").read_text()
    pairs = re.findall(r'new Pair\("([^"]+)", "([^"]+)", (true|false)\)', fixture)
    assert len(pairs) == 15 and sum(p[2] == "true" for p in pairs) == 4
    system = (root / "backend/src/main/resources/ai-knowledge/chat-v1.txt").read_text()
    completed = set()
    for source in resume:
        for line in source.read_text().splitlines():
            prev = json.loads(line)
            if prev["model"] not in (default, fast):
                raise ValueError("Cannot resume another provider's experiment")
            if prev.get("usage") and not prev.get("error"):
                completed.add((prev["id"],prev["arm"]))
    with requests.Session() as session, output.open("x") as out:
        for i,(en,km,eligible) in enumerate(pairs):
            for j,(language,prompt) in enumerate((("English",en),("Khmer",km))):
                for arm in ("AB" if (i+j)%2 == 0 else "BA"):
                    if (2*i+j+1,arm) in completed: continue
                    model = fast if eligible == "true" and arm == "B" else default
                    row = dict(id=2*i+j+1,lang=language,arm=arm,model=model,prompt=prompt,
                               started=datetime.now(timezone.utc).isoformat())
                    data = {"model":model, "messages":[{"role":"system","content":system % language},
                            {"role":"user","content":prompt}], "max_tokens":1024, "thinking":{"type":"disabled"}}
                    start = time.monotonic()
                    try:
                        resp = session.post("https://api.deepseek.com/chat/completions",
                            headers={"Authorization":"Bearer "+key,"Connection":"close"},
                            json=data,timeout=(12,45),allow_redirects=False)
                        row.update(ms=round(1000*(time.monotonic()-start)),http=resp.status_code)
                        if resp.status_code == 200:
                            result = resp.json()
                            c = (result.get("choices") or [{}])[0]
                            row.update(version=result.get("model"),usage=result.get("usage"),
                                finish=c.get("finish_reason"),answer=c.get("message",{}).get("content"))
                            if not row["answer"] or row["finish"] != "stop":
                                row["error"]="incomplete"
                        else:
                            row["error"]="http"
                    except (requests.RequestException,ValueError) as ex:
                        row.update(error=type(ex).__name__,ms=round(1000*(time.monotonic()-start)))
                    out.write(json.dumps(row,ensure_ascii=False)+"\n")
                    out.flush()
                    print(row["id"],arm,row.get("http"),row.get("ms"),row.get("error",""),flush=True)
                    if row.get("http") in (500,502,503,504):
                        time.sleep(5)
                        continue
                    if row.get("error") not in (None,"ReadTimeout","ConnectionError","ConnectTimeout") or (not row.get("error") and not row.get("usage")):
                        raise SystemExit("Stopped on provider or usage failure.")
                    time.sleep(max(0,3.1-(time.monotonic()-start)))

if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--live",action="store_true",required=True)
    parser.add_argument("output",type=Path)
    parser.add_argument("--resume",type=Path,action="append",default=[])
    args=parser.parse_args()
    run(args.output,args.resume)
