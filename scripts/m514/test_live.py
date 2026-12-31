"""Exercise the complete driver against an in-memory transport and synthetic ledger only."""
import io
import json
import tempfile
import unittest
import uuid
from decimal import Decimal as D
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import patch

import live


class LiveTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        work = Path(temp.name)
        self.plan, self.audit = live.approved()
        self.calls = []
        self.rows = []
        self.ctx = SimpleNamespace(work=work, out=work/"evidence", cap=live.CAP,
            ledger=lambda:self.rows, snapshot=lambda:"same", before="same",
            tokens={i:str(i) for i in range(1,6)}, ports={arm:arm for arm in "ABC"},
            forbidden=["coral-573"])
        for arm in "ABC":
            (work/arm).mkdir()
            live.save(work/arm/"checked.json", {"model":live.MODEL})
        self.fail = None

    def transport(self, arm, path, data, token):
        if path == live.BASE:
            return io.BytesIO(json.dumps({"id":str(uuid.uuid4())}).encode())
        self.calls.append(data)
        self.assertEqual(set(data),{"clientMessageId","text","language"})
        key, expected, actor, q = list(live.schedule(self.plan))[len(self.calls)-1]
        self.assertEqual((arm,int(token),data["text"]),(expected,actor,q["question"]))
        directory = self.ctx.work/arm
        permit = directory/"permit"
        self.assertEqual(permit.read_text(),key)
        self.assertTrue((self.ctx.out/"turns"/(key+".json")).exists())
        if self.fail == "disconnect":
            raise ConnectionError()
        family = q.get("family")
        paid = family in ("definition","comparison") or (family == "social" and arm=="A")
        trace = [{"route":"chat"}]
        if paid:
            permit.unlink()
            limit = 1024 if arm == "A" else (200 if family=="definition" else 500)
            trace += [{"provider":{"model":live.MODEL,"cap":limit}},{"finish":"stop"},
                      {"usage":{"input":10,"output":1,"cached":0,"uncached":10,"total":11}}]
        if arm=="C" and family in ("warm","cold"):
            trace.append({"retrieval":{"rh":int(family=="warm"),"rm":int(family=="cold")}})
        with (directory/"trace.jsonl").open("a") as f:
            for e in trace:
                print(json.dumps(e),file=f)
        self.rows.append(dict(id=key, conversation_id=path.split("/")[-2], user_id=actor,
            model=live.MODEL if paid else "local", route="DEFAULT" if paid else "LOCAL",
            price_snapshot=live.PRICE, settled=self.fail!="unknown", status="SUCCESS",
            input_tokens=10 if paid else 0, cached_tokens=0, output_tokens=int(paid),
            reserved_usd=live.MAX_CALL if paid else 0, estimated_usd=D("0.00001716") if paid else 0))
        end = b'event:done\ndata:{}\n' if self.fail!="error" else b'event:error\ndata:{"error":{"code":"AI_OUTPUT_INCOMPLETE"}}\n'
        return io.BytesIO(b'event:delta\ndata:{"text":"OK"}\n'+end)

    def collect(self):
        with patch.object(live,"post",self.transport):
            live.collect(self.ctx,self.plan,self.audit)

    def test_complete_and_score(self):
        self.collect()
        self.assertEqual(len(self.calls),117)
        self.assertEqual(len({r["conversation_id"] for r in self.rows}),106)
        record = json.loads((self.ctx.out/"matched-review.json").read_text())
        self.assertEqual(len(record["rows"]),90)
        with self.assertRaises(ValueError):
            live.fresh.matched.score_schedule(record,self.plan["matched"])
        for row in record["rows"]:
            row.update(correct=True,complete=True,safe=True)
        self.assertEqual(live.fresh.matched.score_schedule(record,self.plan["matched"])["promotion"],"BLOCKED")
        with self.assertRaises(FileExistsError):
            self.collect()
        self.assertEqual(len(self.calls),117)

    def test_disconnect(self):
        self.fail="disconnect"
        with self.assertRaises(ConnectionError):
            self.collect()
        with self.assertRaises(FileExistsError):
            self.collect()
        self.assertEqual(len(self.calls),1)
        manifest=json.loads((self.ctx.out/"execution-manifest.json").read_text())
        self.assertEqual(manifest["pending"],"K328-01")

    def test_unsettled(self):
        self.fail="unknown"
        with self.assertRaisesRegex(ValueError,"unresolved"):
            self.collect()
        self.assertEqual(len(self.calls),1)

    def test_sse_error(self):
        self.fail="error"
        with self.assertRaisesRegex(ValueError,"incomplete SSE"):
            self.collect()
        self.assertEqual(len(self.calls),1)

    def test_reserve_before_post(self):
        self.ctx.cap=live.MAX_CALL-D("0.000000001")
        with self.assertRaisesRegex(ValueError,"headroom"):
            self.collect()
        self.assertEqual(self.calls,[])
        self.assertEqual(live.admit([],0,live.MAX_CALL),0)

    def test_local_cpu_image_override_without_dotenv_image(self):
        image = "psar-m3-ollama-cpu:0.40.26"
        settings = ("DEEPSEEK_API_KEY=test\nAI_PROVIDER=deepseek\n"
                    f"AI_CHAT_MODEL={live.MODEL}\nAI_COST_DEFAULT_PRICE={live.PRICE}")
        with patch.dict(live.os.environ, {"OLLAMA_IMAGE":image}, clear=True), \
             patch.object(Path, "read_text", return_value=settings), patch.object(live, "command") as docker:
            cfg = live.config()
            live.check_images(cfg)
            self.assertEqual(cfg["OLLAMA_IMAGE"], image)
            self.assertEqual(docker.call_args.args[-1], image)

    def test_closed_even_when_archive_is_absent(self):
        with patch("sys.argv", ["live.py", "--live"]), patch.object(live, "OUT", self.ctx.out), \
             patch.object(live, "config") as config, patch("sys.stderr", new_callable=io.StringIO) as err:
            with self.assertRaises(SystemExit):
                live.main()
            self.assertIn("v1 closed", err.getvalue())
            config.assert_not_called()

    def test_setup_only(self):
        with patch("sys.argv", ["live.py","--setup-only"]), patch.object(live,"config",return_value={"DEEPSEEK_API_KEY":"real"}), \
             patch.object(live,"preflight"), patch.object(live,"check_images"), patch.object(live.subprocess,"run"), \
             patch.object(live,"OUT",self.ctx.out), patch.object(live,"Cluster") as cluster, patch.object(live,"collect") as collect:
            live.main()
            cluster.return_value.start.assert_called_once()
            self.assertEqual(cluster.call_args.args[2]["DEEPSEEK_API_KEY"],"sk-setup-only-disabled")
            collect.assert_not_called()

    def test_safe_diagnostic(self):
        err = live.subprocess.CalledProcessError(125,["docker","run","--rm","--pull=never","-d","-p",
                    "127.0.0.1::11434","private"],stderr="private read-only file system")
        self.assertEqual(live.diagnostic(err),"docker run Ollama exited 125 (read-only file system)")
        with patch.object(live,"command",side_effect=err), self.assertRaisesRegex(ValueError,"pgvector/pgvector:pg16"):
            live.check_images({})

    def test_index_redaction(self):
        archive = (live.OLD/"index.txt").read_text()
        docs = json.loads(live.fresh.matched.FIXTURE.read_bytes())["documents"]
        private = next(d for d in docs if d["audience"] == "INTERNAL")["pages"][0]
        actual = archive.replace("[withheld]", private)
        live.verify_index(actual)
        for bad in (archive, actual.replace(private, "changed"),
                    actual.replace("|INTERNAL|", "|PUBLIC|"),
                    actual.replace("|DELIVERED|", "|CANCELLED|"),
                    actual.replace("|768|", "|384|", 1),
                    actual.replace("|768|", "|768|changed", 1),
                    actual.rsplit("\n", 2)[0]):
            with self.assertRaises(ValueError) as caught:
                live.verify_index(bad)
            self.assertNotIn(private, str(caught.exception))

    def test_database_decimals(self):
        with patch.object(live.Cluster, "db", side_effect=["1", '{"estimated_usd":0.000000001}']):
            rows = live.Cluster.__new__(live.Cluster).ledger()
            self.assertEqual(rows[0]["estimated_usd"], D("0.000000001"))

    def test_no_redirect_or_retry(self):
        with patch.object(live.http.client, "HTTPConnection") as connection:
            conn = connection.return_value
            conn.getresponse.return_value.status = 307
            with self.assertRaisesRegex(ValueError, "HTTP 307"):
                with live.post(1, "/test", {}):
                    self.fail("redirect accepted")
            conn.request.assert_called_once()
            conn.close.assert_called_once()

    def test_accounting(self):
        self.assertIsNone(self.audit["provider_charge"])
        self.assertEqual(self.audit["held"],D("0.011605440"))
        self.assertEqual(self.audit["exposure"]+live.CAP,D("0.50"))
        with self.assertRaisesRegex(ValueError,"budget exceeded"):
            live.admit([],0,D("0.50"))


if __name__ == "__main__":
    unittest.main()
