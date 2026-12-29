ALTER TABLE ai_memory_items ADD COLUMN semantic_data JSONB;

-- V16 kept the current preference locally, including corrections awaiting delivery.
UPDATE ai_memory_items
SET semantic_data = CASE WHEN NOT deleted THEN
        jsonb_build_object('key', 'preferred_brand', 'value', value_text) END,
    value_text = NULL
WHERE kind = 'BRAND';

ALTER TABLE ai_memory_items ADD CONSTRAINT chk_memory_payload CHECK (
    (kind = 'EPISODE' AND semantic_data IS NULL)
    OR (kind = 'BRAND' AND value_text IS NULL AND (
        (deleted AND semantic_data IS NULL)
        OR (NOT deleted AND semantic_data IS NOT NULL
            AND semantic_data = jsonb_build_object('key', 'preferred_brand', 'value', semantic_data->>'value')
            AND COALESCE(semantic_data->>'value', '') IN ('Samsung','Lenovo','Apple','Dell','Asus','Acer','HP','Xiaomi'))
    ))
);
CREATE UNIQUE INDEX uq_memory_brand_scope ON ai_memory_items(user_id, actor_role) WHERE kind = 'BRAND';
