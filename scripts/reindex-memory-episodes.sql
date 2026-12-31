-- Run with psql -v episode_model=MODEL after stopping workers for the previous model.
-- The broker receives only job IDs. Workers check consent and source again on delivery.
INSERT INTO outbox_events(id, aggregate_type, aggregate_id, event_type, schema_version,
                          payload, created_at, next_attempt_at)
SELECT gen_random_uuid(), 'MemoryJob', j.id, 'ai.memory.extract.requested', 1,
       jsonb_build_object('id', j.id), now(), now()
FROM ai_memory_jobs j
JOIN ai_memory_items i ON i.id=j.item_id AND i.revision=j.revision
JOIN ai_memory_consent c ON c.user_id=i.user_id AND c.revision=i.consent_revision
JOIN users u ON u.id=i.user_id AND u.is_active AND u.role=i.actor_role
JOIN chat_messages m ON m.id=i.source_id AND m.actor_role=i.actor_role
JOIN chat_conversations h ON h.id=m.conversation_id AND h.user_id=i.user_id
WHERE i.kind='EPISODE' AND NOT i.deleted AND c.enabled AND c.expires_at>now() AND i.expires_at>now()
  AND m.status='COMPLETED' AND m.role='ASSISTANT' AND trim(:'episode_model')<>''
  AND NOT EXISTS (SELECT 1 FROM ai_episodic_memories e WHERE e.id=i.id
                  AND e.embedding_model=:'episode_model' AND e.revision=i.revision)
  AND NOT EXISTS (SELECT 1 FROM outbox_events o WHERE o.aggregate_type='MemoryJob'
                  AND o.aggregate_id=j.id AND o.status='PENDING')
ORDER BY j.id LIMIT 250;
