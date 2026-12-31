"""No provider, credentials, Docker or HTTP. Simulate the actual six-position loop."""
import io
import json
from pathlib import Path
from tempfile import TemporaryDirectory
from types import SimpleNamespace
import unittest
from unittest.mock import patch
import uuid

import run
from run import d, live, D


class RunnerTest(unittest.TestCase):
    def setUp(self):
        temp = TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        root = Path(temp.name)
        self.cases, _ = d.prepare()
        self.calls, self.rows = [], []
        self.fail = None
        self.ctx = SimpleNamespace(work=root, out=root/"evidence", cap=d.CEILING,
            before="before", snapshot=lambda:"before", ledger=lambda:self.rows,
            ports={a:a for a in "ABC"}, tokens={n:str(n) for n in range(1,5)}, forbidden=[])
        for arm in "ABC":
            (root/arm).mkdir()
            live.save(root/arm/"checked.json", {})

    def post(self, arm, path, data, token):
        if path == live.BASE:
            return io.BytesIO(json.dumps(dict(id=str(uuid.uuid4()))).encode())
        i = len(self.calls)
        case = self.cases[i]
        self.calls.append(case["id"])
        self.assertEqual(data, dict(clientMessageId=data["clientMessageId"],
                                    text=case["question"],language=case["lang"]))
        self.assertEqual(arm,case["arm"])
        manifest = json.loads((self.ctx.out/"execution-manifest.json").read_bytes())
        self.assertEqual(manifest["pending"],case["id"])
        cap = case["cap"]
        self.assertEqual(D(manifest["heldUSD"]),d.reserve(cap))
        folder = self.ctx.work/arm
        permit = folder/"permit"
        events = []
        if cap:
            self.assertTrue(manifest["localReview"])
            self.assertEqual(permit.read_text(),case["id"])
            permit.unlink()
            if self.fail == "disconnect":
                raise ConnectionError()
            text = "Synthetic reply."
            trace = [{"provider":dict(cap=cap,model=live.MODEL)},{"finish":"stop"},
                     {"usage":dict(input=10,output=1,cached=0,uncached=10,total=11)}]
        else:
            self.assertFalse(permit.exists())
            text = "Wrong" if self.fail == "answer" else run.local_answer(i,case)
            page = case["page"]
            title, number = page.split("#")
            trace = [{"ranked":[page]}]
            events.append(("citation",dict(citation=dict(title=title,page=int(number)))))
        with (folder/"trace.jsonl").open("a") as f:
            for record in trace:
                print(json.dumps(record),file=f)
        self.rows.append(dict(id=case["id"],conversation_id=path.split("/")[-2],user_id=int(token),
            price_snapshot=live.PRICE,model=live.MODEL if cap else "local",route="DEFAULT" if cap else "LOCAL",
            status="SUCCESS", settled=True, input_tokens=10 if cap else 0, output_tokens=int(bool(cap)),
            cached_tokens=0,reserved_usd=d.reserve(cap),estimated_usd=D("0.000017160") if cap else D("0E-9")))
        events = [("delta",dict(text=text)),*events,("done",{})]
        return io.BytesIO("".join(f"event:{e}\ndata:{json.dumps(v)}\n" for e,v in events).encode())

    def execute(self):
        with patch.object(live,"post",self.post):
            return run.collect(self.ctx)

    def test_six_and_no_replay(self):
        result = self.execute()
        self.assertEqual(result["estimated_usd"],D("0.000051480"))
        self.assertEqual(result["exposure"],D("0.049814072"))
        self.assertEqual(len(self.calls),6)
        self.rows.clear()
        with self.assertRaises(FileExistsError):
            self.execute()
        self.assertEqual(len(self.calls),6)

    def test_local_review_blocks_paid_stage(self):
        self.fail="answer"
        with self.assertRaisesRegex(ValueError,"local answer"):
            self.execute()
        self.assertEqual(self.calls,["D329-01"])

    def test_latency_stop(self):
        with patch.object(live.time,"monotonic",side_effect=[0,3.1,4]):
            with self.assertRaisesRegex(ValueError,"3000"):
                self.execute()
        self.assertEqual(len(self.calls),1)

    def test_disconnect_retains_reservation(self):
        self.fail="disconnect"
        with self.assertRaises(ConnectionError):
            self.execute()
        manifest=json.loads((self.ctx.out/"execution-manifest.json").read_bytes())
        self.assertEqual((len(self.calls),manifest["pending"],D(manifest["heldUSD"])),
                         (4,"D329-04",D("0.011605440")))

    def test_refuse_lower_daily_budget(self):
        with patch.object(live,"config",return_value=dict(AI_COST_DAILY_USD="0.02",
                AI_COST_USER_DAILY_USD="0.2",AI_COST_CONVERSATION_USD="0.02")):
            with self.assertRaisesRegex(ValueError,"configured limit"):
                run.settings()


if __name__ == "__main__":
    unittest.main()
