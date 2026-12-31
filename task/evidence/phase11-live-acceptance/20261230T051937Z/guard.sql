-- Scratch DB only. Install after Flyway, before first request, shared by all arms.
CREATE FUNCTION acceptance_limit() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE used numeric; attempts int; unknowns int;
BEGIN
  PERFORM pg_advisory_xact_lock(113050001);
  SELECT coalesce(sum(coalesce(estimated_usd,reserved_usd)),0), count(*),
         count(*) filter (where coalesce(estimated_usd,reserved_usd) is null)
  INTO used, attempts, unknowns FROM ai_usage;
  IF attempts >= 102 OR unknowns > 0 OR
     (NEW.status = 'RESERVED' AND
      (NEW.model <> 'deepseek-v4-pro' OR NEW.route <> 'DEFAULT'
       OR NEW.reserved_usd IS NULL OR NEW.reserved_usd <= 0 OR used + NEW.reserved_usd > 0.50))
  THEN RAISE EXCEPTION 'Acceptance budget exhausted or model not permitted';
  END IF;
  RETURN NEW;
END $$;
CREATE TRIGGER acceptance_limit BEFORE INSERT ON ai_usage FOR EACH ROW EXECUTE FUNCTION acceptance_limit();
