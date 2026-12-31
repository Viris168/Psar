ALTER TABLE chat_messages ADD COLUMN attempt BIGINT NOT NULL DEFAULT 1 CHECK (attempt > 0);
ALTER TABLE chat_messages ADD COLUMN attempt_started_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP;
UPDATE chat_messages SET attempt_started_at = created_at WHERE status = 'STREAMING';
CREATE INDEX idx_chat_stale_attempt ON chat_messages(status, attempt_started_at);
