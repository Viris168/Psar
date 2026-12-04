-- V12: delivery companies get a public_id (the API used to expose the internal id)
-- NEVER edit this file after it has run. Add V{n}__*.sql instead.

-- Existing rows get a random UUID. Addresses and orders keep referencing the internal id.
ALTER TABLE delivery_companies ADD COLUMN public_id UUID NOT NULL UNIQUE DEFAULT gen_random_uuid();
