-- A version can have only one writer. Expired attempts are reclaimed by the worker.
ALTER TABLE documents
    ADD COLUMN attempt_id uuid,
    ADD COLUMN lease_until timestamptz,
    ADD COLUMN failures integer NOT NULL DEFAULT 0,
    ADD COLUMN withdrawn boolean NOT NULL DEFAULT false,
    ADD COLUMN expected_chunks integer CHECK (expected_chunks > 0),
    ADD COLUMN pipeline text,
    ADD COLUMN file_hash text,
    ADD CONSTRAINT valid_publication CHECK (NOT withdrawn OR NOT is_current);
CREATE INDEX idx_policy_leases ON documents(lease_until) WHERE status='PROCESSING';

-- Existing rows receive a searchable text copy, but require reindexing under a known pipeline.
ALTER TABLE vector_store
    ADD COLUMN terms tsvector GENERATED ALWAYS AS
      (to_tsvector('simple'::regconfig,coalesce(metadata->>'searchText',content))) STORED,
    ADD COLUMN identifiers text[] NOT NULL DEFAULT '{}';
CREATE INDEX idx_policy_terms ON vector_store USING gin(terms);
CREATE INDEX idx_policy_codes ON vector_store USING gin(identifiers);
