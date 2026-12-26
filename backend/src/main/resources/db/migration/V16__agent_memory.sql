ALTER TABLE chat_conversations ADD COLUMN memory_floor BIGINT NOT NULL DEFAULT 0;
ALTER TABLE chat_conversations ADD COLUMN memory_revision BIGINT NOT NULL DEFAULT 0;

CREATE TABLE ai_memory_consent (
    user_id BIGINT PRIMARY KEY REFERENCES users(id),
    enabled BOOLEAN NOT NULL DEFAULT FALSE,
    revision BIGINT NOT NULL DEFAULT 0,
    expires_at TIMESTAMP WITH TIME ZONE
);
CREATE TABLE ai_memory_items (
    id UUID PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(id),
    actor_role VARCHAR(12) NOT NULL,
    kind VARCHAR(16) NOT NULL CHECK (kind IN ('BRAND','EPISODE')),
    source_id UUID REFERENCES chat_messages(id) ON DELETE SET NULL,
    consent_revision BIGINT NOT NULL,
    revision BIGINT NOT NULL,
    value_text VARCHAR(160),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    deleted BOOLEAN NOT NULL DEFAULT FALSE,
    UNIQUE(source_id,kind)
);
CREATE INDEX idx_memory_owner ON ai_memory_items(user_id,actor_role,consent_revision);
CREATE TABLE ai_memory_jobs (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    item_id UUID NOT NULL REFERENCES ai_memory_items(id),
    revision BIGINT NOT NULL,
    UNIQUE(item_id,revision)
);
CREATE TABLE ai_episodic_memories (
    id UUID PRIMARY KEY REFERENCES ai_memory_items(id) ON DELETE CASCADE,
    user_id BIGINT NOT NULL,
    conversation_id UUID NOT NULL,
    source_id UUID NOT NULL REFERENCES chat_messages(id) ON DELETE CASCADE,
    actor_role VARCHAR(12) NOT NULL,
    event_type VARCHAR(40) NOT NULL,
    summary VARCHAR(160) NOT NULL,
    embedding_model TEXT NOT NULL,
    embedding vector(768) NOT NULL,
    consent_revision BIGINT NOT NULL,
    revision BIGINT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at TIMESTAMPTZ NOT NULL,
    FOREIGN KEY (conversation_id,user_id) REFERENCES chat_conversations(id,user_id) ON DELETE CASCADE,
    UNIQUE (source_id,event_type,embedding_model)
);

-- A deleted source must invalidate previously cached exchanges even before TTL expiry.
CREATE FUNCTION ai_invalidate_deleted_message() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    UPDATE chat_conversations SET memory_revision = memory_revision + 1 WHERE id = OLD.conversation_id;
    RETURN OLD;
END;
$$;
CREATE TRIGGER ai_invalidate_history AFTER DELETE ON chat_messages
    FOR EACH ROW EXECUTE FUNCTION ai_invalidate_deleted_message();
