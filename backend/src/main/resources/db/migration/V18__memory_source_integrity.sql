-- An episode must point to a message in its own conversation and role.
ALTER TABLE chat_messages ADD CONSTRAINT uq_memory_message_scope
    UNIQUE (id, conversation_id, actor_role);
ALTER TABLE ai_episodic_memories ADD CONSTRAINT fk_episode_message_scope
    FOREIGN KEY (source_id, conversation_id, actor_role)
    REFERENCES chat_messages(id, conversation_id, actor_role) ON DELETE CASCADE;

-- Scrub the payload in the same transaction as source deletion. Keep job references inert.
CREATE FUNCTION ai_forget_source() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    UPDATE ai_memory_items
       SET deleted = TRUE, value_text = NULL, semantic_data = NULL, revision = revision + 1
     WHERE source_id = OLD.id AND NOT deleted;
    RETURN OLD;
END;
$$;
CREATE TRIGGER ai_forget_source BEFORE DELETE ON chat_messages
    FOR EACH ROW EXECUTE FUNCTION ai_forget_source();

UPDATE ai_memory_items SET deleted = TRUE, value_text = NULL, semantic_data = NULL, revision = revision + 1
 WHERE source_id IS NULL AND NOT deleted;
DELETE FROM ai_episodic_memories e USING ai_memory_items i
 WHERE e.id = i.id AND (i.deleted OR i.revision <> e.revision);
