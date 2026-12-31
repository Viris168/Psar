import unittest
from unittest.mock import patch
import packet as d


class Diagnostic(unittest.TestCase):
    def setUp(self):
        self.rows = []
        cases, self.audit = d.prepare(assessing=True)
        for q, actor in zip(cases, d.ACTORS, strict=True):
            cap, key = q["cap"], q["id"]
            row = {k:q[k] for k in ("id", "arm", "lang", "question")}
            row.update(client="c"+key, conversation="t"+key, actor=actor, first_ms=100,
                       completion_ms=4000, status="done", answer="Synthetic.")
            row["ledger"] = dict(id=key, user_id=actor, conversation_id="t"+key, settled=True,
                status="SUCCESS", route="DEFAULT" if cap else "LOCAL", reserved_usd=d.reserve(cap),
                estimated_usd="0.000017160" if cap else "0E-9", model=d.live.MODEL if cap else "local",
                price_snapshot=d.live.PRICE if cap else None, input_tokens=10 if cap else 0,
                output_tokens=int(bool(cap)), cached_tokens=0)
            if cap:
                row["trace"] = [{"requestNs":1},{"firstContentNs":11},{"bufferStartNs":12},{"releaseNs":22},
                                {"provider":{"cap":cap, "model":d.live.MODEL}}, {"finish":"stop"},
                                {"usage":dict(input=10,cached=0,uncached=10,output=1,total=11)}]
            else:
                title, page = q["page"].split("#")
                row["citations"] = [dict(title=title,page=int(page))]
                row["trace"] = [{"ranked":q["candidates"]}]
            self.rows.append(row)

    def test_estimates_and_latency(self):
        self.rows[4]["first_ms"] = 3001
        summary = d.assess(self.rows)
        self.assertEqual(summary["estimated_usd"], d.D("0.000223080"))
        self.assertTrue(summary["local_within_target"])
        self.assertFalse(summary["generated_within_target"])
        self.assertEqual(summary["promotion"], "BLOCKED")

    def test_replays(self):
        with patch.object(d, "historical",return_value=[self.rows[0]]):
            with self.assertRaisesRegex(ValueError, "prior prompt"):
                d.prepare(assessing=True)
        self.rows[0]["client"] = next(d.historical())["client"]
        with self.assertRaisesRegex(ValueError, "prior identity"):
            d.assess(self.rows)

    def test_usage_failure(self):
        self.rows[-1]["ledger"].update(settled=False,estimated_usd=None)
        with self.assertRaisesRegex(ValueError, "unresolved"):
            d.assess(self.rows)

    def test_no_fallback(self):
        self.rows[0]["trace"].append({"provider":{}})
        with self.assertRaisesRegex(ValueError, "transport"):
            d.assess(self.rows)

    def test_incomplete_stream(self):
        self.rows[-1]["trace"][-2]["finish"] = "length"
        with self.assertRaisesRegex(ValueError, "finish"):
            d.assess(self.rows)

    def test_timing(self):
        self.assertEqual(d.stages(self.rows[3])["buffer_ms"], 0.00001)
        self.rows[3]["trace"][3]["releaseNs"] = 10
        with self.assertRaisesRegex(ValueError, "stage order"):
            d.assess(self.rows)

    def test_sql_limits(self):
        import test_spending_guard as pg
        sql = pg.SCHEMA.read_text() + d.GUARD.read_text() + """
        DO $test$
        DECLARE i integer; actor integer; amount numeric; denied boolean;
        BEGIN
          FOR i IN 1..16 LOOP
            actor := (ARRAY[1,1,1,4,4,4,4,4,4,4,4,4,4,4,4,4])[i];
            amount := (ARRAY[0,0,0,0.011605440,0.011605440,0.011605440,0.011605440,0.012793440,0.012793440,0.012793440,0.012793440,0.012793440,0.012793440,0.012793440,0.011605440,0.011605440])[i];
            IF i <= 3 THEN
              INSERT INTO ai_usage(id,user_id,conversation_id,model,route,cohort,status,reserved_usd,
                estimated_usd,input_tokens,output_tokens,settled)
              VALUES(gen_random_uuid(),actor,gen_random_uuid(),'local','LOCAL','OFF','SUCCESS',0,0,0,0,true);
            ELSE
              INSERT INTO ai_usage(id,user_id,conversation_id,model,route,cohort,status,reserved_usd,price_snapshot)
              VALUES(gen_random_uuid(),actor,gen_random_uuid(),'deepseek-v4-pro','DEFAULT','OFF','RESERVED',
                     amount,'dsv4pro-peak-20261229:1.32:0.044:3.96');
              IF i = 4 THEN
                denied := false;
                BEGIN
                  INSERT INTO ai_usage(id,user_id,conversation_id,model,route,cohort,status,reserved_usd,price_snapshot)
                  VALUES(gen_random_uuid(),4,gen_random_uuid(),'deepseek-v4-pro','DEFAULT','OFF','RESERVED',
                        0.011605440,'dsv4pro-peak-20261229:1.32:0.044:3.96');
                EXCEPTION WHEN raise_exception THEN denied := true;
                END;
                IF NOT denied THEN RAISE EXCEPTION 'Pending reservation admitted another request'; END IF;
              END IF;
              UPDATE ai_usage SET status='SUCCESS',settled=true,input_tokens=1,output_tokens=1,
                estimated_usd=amount WHERE status='RESERVED';
            END IF;
          END LOOP;
          IF (SELECT sum(estimated_usd) FROM ai_usage) <> 0.159186720 THEN RAISE EXCEPTION 'Wrong total'; END IF;
          denied := false;
          BEGIN
            INSERT INTO ai_usage(id,user_id,conversation_id,model,route,cohort,status,reserved_usd,
              estimated_usd,input_tokens,output_tokens,settled)
            VALUES(gen_random_uuid(),1,gen_random_uuid(),'local','LOCAL','OFF','SUCCESS',0,0,0,0,true);
          EXCEPTION WHEN raise_exception THEN denied := true;
          END;
          IF NOT denied THEN RAISE EXCEPTION 'Seventeenth turn admitted'; END IF;
        END $test$;
        SELECT 'guard checks passed';
        """
        pg.SpendingGuardTest().run_guard(sql)


if __name__ == "__main__":
    unittest.main()
