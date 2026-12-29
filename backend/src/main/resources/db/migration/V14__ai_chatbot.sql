-- Chat history and document ingestion are application-owned. Flyway owns the vector schema.
CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE chat_conversations (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id BIGINT NOT NULL REFERENCES users(id),
    title VARCHAR(200) NOT NULL DEFAULT '',
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (id, user_id)
);
CREATE INDEX idx_chat_owner ON chat_conversations(user_id, updated_at DESC, id DESC);

CREATE TABLE chat_messages (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    conversation_id UUID NOT NULL REFERENCES chat_conversations(id),
    position BIGINT GENERATED ALWAYS AS IDENTITY,
    client_message_id UUID NOT NULL,
    role VARCHAR(12) NOT NULL CHECK (role IN ('USER','ASSISTANT','TOOL')),
    actor_role VARCHAR(12) NOT NULL CHECK (actor_role IN ('ADMIN','MANAGER','STAFF','CUSTOMER')),
    language VARCHAR(2) NOT NULL CHECK (language IN ('en','km')),
    status VARCHAR(16) NOT NULL CHECK (status IN ('STREAMING','COMPLETED','INTERRUPTED','FAILED')),
    content TEXT NOT NULL DEFAULT '',
    tool_name VARCHAR(100),
    citations JSONB NOT NULL DEFAULT '[]' CHECK (jsonb_typeof(citations) = 'array'),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (conversation_id, position)
);
-- One request and one resumable reply per turn. Multiple tool results are allowed.
CREATE UNIQUE INDEX uq_chat_turn ON chat_messages(conversation_id, client_message_id, role)
    WHERE role IN ('USER','ASSISTANT');

CREATE TABLE ai_pending_actions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    conversation_id UUID NOT NULL,
    user_id BIGINT NOT NULL,
    client_message_id UUID NOT NULL,
    action_type VARCHAR(40) NOT NULL CHECK (action_type = 'CREATE_PURCHASE_ORDER'),
    payload JSONB NOT NULL CHECK (jsonb_typeof(payload) = 'object'),
    status VARCHAR(12) NOT NULL DEFAULT 'WAITING'
        CHECK (status IN ('WAITING','CONFIRMED','REJECTED','EXPIRED')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at TIMESTAMPTZ NOT NULL CHECK (expires_at > created_at),
    po_no VARCHAR(20) UNIQUE REFERENCES purchase_orders(po_no),
    FOREIGN KEY (conversation_id, user_id) REFERENCES chat_conversations(id, user_id),
    UNIQUE (conversation_id, client_message_id, action_type),
    CHECK ((status = 'CONFIRMED') = (po_no IS NOT NULL))
);
CREATE INDEX idx_ai_waiting_expiry ON ai_pending_actions(expires_at) WHERE status = 'WAITING';

CREATE TABLE documents (
    indexing_id BIGINT GENERATED ALWAYS AS IDENTITY UNIQUE,
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    document_key UUID NOT NULL DEFAULT gen_random_uuid(),
    version INTEGER NOT NULL DEFAULT 1 CHECK (version > 0),
    file_name TEXT NOT NULL,
    storage_key TEXT NOT NULL UNIQUE,
    uploaded_by BIGINT NOT NULL REFERENCES users(id),
    audience VARCHAR(12) NOT NULL CHECK (audience IN ('PUBLIC','INTERNAL')),
    status VARCHAR(12) NOT NULL DEFAULT 'PROCESSING' CHECK (status IN ('PROCESSING','READY','FAILED')),
    is_current BOOLEAN NOT NULL DEFAULT FALSE CHECK (NOT is_current OR status = 'READY'),
    embedding_model TEXT NOT NULL,
    error_code VARCHAR(80),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (document_key, version)
);
CREATE UNIQUE INDEX uq_document_current ON documents(document_key) WHERE is_current;

-- Keep Spring AI's four writable columns. Each document UUID identifies one version.
CREATE TABLE vector_store (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    content TEXT NOT NULL,
    metadata JSONB NOT NULL,
    embedding vector(768) NOT NULL,
    document_id UUID GENERATED ALWAYS AS ((metadata->>'documentId')::uuid) STORED NOT NULL
        REFERENCES documents(id) ON DELETE CASCADE,
    chunk_index INTEGER GENERATED ALWAYS AS ((metadata->>'chunkIndex')::int) STORED NOT NULL,
    CHECK (chunk_index >= 0),
    UNIQUE (document_id, chunk_index)
);
