"""No network. Read closed accounting records and use a disposable single-user PostgreSQL cluster."""
from decimal import Decimal
import json
from pathlib import Path
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
ARCHIVE = ROOT / "task/evidence/phase11-live-acceptance/20261230T100620Z"
SCHEMA = ROOT / "backend/src/main/resources/db/migration/V20__ai_usage.sql"
GUARD = ROOT / "task/acceptance/m327/guard.sql"


class SpendingGuardTest(unittest.TestCase):
    def test_closed_attempts_and_exposure(self):
        attempts = json.loads((ARCHIVE / "execution-manifest.json").read_text())["attempts"]
        self.assertEqual(attempts, [f"KM{i:02}" for i in range(1,16)] + [f"M{i:03}" for i in range(1,23)])
        rows = [json.loads(line, parse_float=Decimal)
                for line in (ARCHIVE / "ledger-final.jsonl").read_text().splitlines()]
        self.assertEqual(len({r["id"] for r in rows}), 37)
        for key, row in zip(attempts, rows, strict=True):
            turn = json.loads((ARCHIVE / "turns" / (key + ".json")).read_text())
            self.assertEqual(turn["ledger"]["id"], row["id"])
            self.assertEqual(row["settled"], key != "M022")
        self.assertIsNone(rows[-1]["estimated_usd"])
        self.assertEqual(rows[-1]["reserved_usd"], Decimal("0.011605440"))
        self.assertEqual(sum(r["estimated_usd"] for r in rows[:-1]), Decimal("0.006620240"))

    def test_postgres_refuses_unresolved_and_excess_across_actors(self):
        # Separate insert statements exercise the real trigger. A rejected operation
        # must raise the trigger's own exception, never a schema or setup error.
        sql = SCHEMA.read_text() + GUARD.read_text() + """
        DO $test$
        DECLARE rejection text;
        BEGIN
          INSERT INTO ai_usage(id,user_id,conversation_id,model,route,cohort,status,reserved_usd,settled)
          VALUES(gen_random_uuid(),1,gen_random_uuid(),'deepseek-v4-pro','DEFAULT','OFF','RESERVED',0.011605440,false);
          UPDATE ai_usage SET status='FAILED',error_code='OTHER';
          BEGIN
            INSERT INTO ai_usage(id,user_id,conversation_id,model,route,cohort,status,reserved_usd,settled)
            VALUES(gen_random_uuid(),2,gen_random_uuid(),'deepseek-v4-pro','DEFAULT','OFF','RESERVED',0.01,false);
          EXCEPTION WHEN raise_exception THEN rejection := SQLERRM;
          END;
          IF rejection IS DISTINCT FROM 'Stop diagnostic and reconcile ledger' THEN
            RAISE EXCEPTION 'Unresolved usage did not block the next actor';
          END IF;

          -- Independent synthetic boundary case, never connected to the archived ledger.
          TRUNCATE ai_usage;
          INSERT INTO ai_usage(id,user_id,conversation_id,model,route,cohort,status,reserved_usd,settled)
          VALUES(gen_random_uuid(),1,gen_random_uuid(),'deepseek-v4-pro','DEFAULT','OFF','RESERVED',0.49,false);
          UPDATE ai_usage SET status='SUCCESS',settled=true,input_tokens=1,output_tokens=1,estimated_usd=0.49;
          rejection := NULL;
          BEGIN
            INSERT INTO ai_usage(id,user_id,conversation_id,model,route,cohort,status,reserved_usd,settled)
            VALUES(gen_random_uuid(),2,gen_random_uuid(),'deepseek-v4-pro','DEFAULT','OFF','RESERVED',0.010000001,false);
          EXCEPTION WHEN raise_exception THEN rejection := SQLERRM;
          END;
          IF rejection IS DISTINCT FROM 'Invalid reservation or aggregate budget exceeded' THEN
            RAISE EXCEPTION 'Aggregate limit failed';
          END IF;
          INSERT INTO ai_usage(id,user_id,conversation_id,model,route,cohort,status,reserved_usd,settled)
          VALUES(gen_random_uuid(),2,gen_random_uuid(),'deepseek-v4-pro','DEFAULT','OFF','RESERVED',0.01,false);
          IF (SELECT sum(coalesce(estimated_usd,reserved_usd)) FROM ai_usage) <> 0.50 THEN
            RAISE EXCEPTION 'Incorrect boundary total';
          END IF;
        END $test$;
        SELECT 'guard checks passed';
        """
        self.run_guard(sql)
        fresh = (ROOT / "task/acceptance/m328-v1/guard.sql").read_text()
        self.run_guard(sql.replace(GUARD.read_text(),fresh)
                       .replace("0.49", "0.471774320").replace("<> 0.50", "<> 0.481774320"))

    def run_guard(self, sql):
        binaries = Path(subprocess.check_output(["pg_config","--bindir"], text=True).strip())
        with tempfile.TemporaryDirectory() as db:
            subprocess.run([binaries/"initdb", "-D", db, "--no-sync", "--locale=C"],
                           check=True, capture_output=True)
            result = subprocess.run([binaries/"postgres", "--single", "-j", "-D", db, "postgres"],
                                    input=sql.replace("\n\n","\n")+"\n\n", text=True,
                                    capture_output=True, check=True)
            self.assertIn("guard checks passed", result.stdout, result.stderr)
            self.assertNotIn("ERROR:", result.stderr, result.stderr)


if __name__ == "__main__":
    unittest.main()
