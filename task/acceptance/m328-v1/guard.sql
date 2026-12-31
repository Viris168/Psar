-- v1 only. Prior exposure USD 0.018225680 retained against USD 0.50. Lower further if any other charges apply.
-- Disposable shared acceptance database only. Install after Flyway, before the first turn.
-- Run serially. Never reset this ledger between phases or arms.
CREATE FUNCTION acceptance_limit() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE used numeric; attempts bigint; unresolved bigint;
BEGIN
  PERFORM pg_advisory_xact_lock(113050001);
  SELECT coalesce(sum(estimated_usd), 0), count(*),
         count(*) FILTER (WHERE settled IS NOT TRUE OR estimated_usd IS NULL
                          OR estimated_usd < 0 OR status <> 'SUCCESS')
    INTO used, attempts, unresolved FROM ai_usage;
  IF attempts >= 117 OR unresolved > 0 OR used > 0.481774320 THEN
    RAISE EXCEPTION 'Stop diagnostic and reconcile ledger';
  END IF;
  IF NEW.status = 'RESERVED' THEN
    IF NEW.model IS DISTINCT FROM 'deepseek-v4-pro' OR NEW.route IS DISTINCT FROM 'DEFAULT'
       OR NEW.reserved_usd IS NULL OR NEW.reserved_usd <= 0
       OR used + NEW.reserved_usd > 0.481774320 OR NEW.settled IS NOT FALSE
       OR NEW.estimated_usd IS NOT NULL THEN
      RAISE EXCEPTION 'Invalid reservation or aggregate budget exceeded';
    END IF;
  ELSIF NEW.status IS NULL OR NEW.status NOT IN ('SUCCESS','FAILED','BLOCKED')
     OR NEW.settled IS NOT TRUE OR NEW.estimated_usd IS DISTINCT FROM 0
     OR NEW.reserved_usd IS DISTINCT FROM 0
     OR (NEW.status <> 'BLOCKED' AND (NEW.route IS DISTINCT FROM 'LOCAL' OR NEW.model IS DISTINCT FROM 'local')) THEN
    RAISE EXCEPTION 'Unexpected diagnostic usage entry';
  END IF;
  RETURN NEW;
END $$;
CREATE TRIGGER acceptance_limit BEFORE INSERT ON ai_usage FOR EACH ROW EXECUTE FUNCTION acceptance_limit();
