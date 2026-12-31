-- Disposable diagnostic database only. Three local turns then thirteen adaptive calls.
CREATE FUNCTION diagnostic_limit() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
  n integer;
  used numeric;
  bad integer;
  budgets numeric[] := ARRAY[0,0,0,0.011605440,0.011605440,0.011605440,0.011605440,0.012793440,0.012793440,0.012793440,0.012793440,0.012793440,0.012793440,0.012793440,0.011605440,0.011605440];
  actors integer[] := ARRAY[1,1,1,4,4,4,4,4,4,4,4,4,4,4,4,4];
BEGIN
  PERFORM pg_advisory_xact_lock(113050001);
  SELECT count(*), coalesce(sum(estimated_usd),0),
         count(*) FILTER (WHERE status IS DISTINCT FROM 'SUCCESS' OR settled IS NOT TRUE
           OR estimated_usd IS NULL OR reserved_usd IS NULL OR estimated_usd > reserved_usd)
    INTO n, used, bad FROM ai_usage;
  IF n >= 16 OR bad <> 0 OR NEW.user_id IS DISTINCT FROM actors[n+1]
     OR NEW.reserved_usd IS DISTINCT FROM budgets[n+1]
     OR used + budgets[n+1] > 0.180000000
     OR EXISTS (SELECT 1 FROM ai_usage WHERE conversation_id = NEW.conversation_id)
  THEN RAISE EXCEPTION 'Diagnostic sequence or exposure violation';
  END IF;
  IF n < 3 THEN
    IF NEW.route IS DISTINCT FROM 'LOCAL' OR NEW.model IS DISTINCT FROM 'local'
       OR NEW.status IS DISTINCT FROM 'SUCCESS' OR NEW.settled IS NOT TRUE
       OR NEW.estimated_usd IS DISTINCT FROM 0
    THEN RAISE EXCEPTION 'Local policy required'; END IF;
  ELSIF NEW.route IS DISTINCT FROM 'DEFAULT' OR NEW.model IS DISTINCT FROM 'deepseek-v4-pro'
     OR NEW.price_snapshot IS DISTINCT FROM 'dsv4pro-peak-20261229:1.32:0.044:3.96'
     OR NEW.status IS DISTINCT FROM 'RESERVED' OR NEW.settled IS NOT FALSE
     OR NEW.estimated_usd IS NOT NULL
  THEN RAISE EXCEPTION 'Unexpected paid reservation';
  END IF;
  RETURN NEW;
END $$;
CREATE TRIGGER diagnostic_limit BEFORE INSERT ON ai_usage FOR EACH ROW EXECUTE FUNCTION diagnostic_limit();
